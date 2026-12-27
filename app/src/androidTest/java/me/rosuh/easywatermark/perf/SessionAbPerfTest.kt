package me.rosuh.easywatermark.perf

import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.util.Log
import androidx.compose.ui.platform.AndroidUiDispatcher
import androidx.core.net.toUri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.datastore.createPreferencesDataStore
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.AndroidExportPipelinePort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.utils.bitmap.probeEncodedSize
import org.junit.After
import org.junit.Before
import org.junit.FixMethodOrder
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters
import java.io.File
import java.util.Locale
import kotlin.math.ceil

/**
 * Edits and exports through the product Session, for an A/B between two checkouts: this file is the
 * same in both, and [SessionAbEditor] holds what their editors do differently. Local harness only,
 * **not** a CI gate and it never asserts a duration.
 *
 * Opt-in: without `-e ewmPerf 1` every method returns at once. Arguments:
 * - `ewmPerfFixtures` device directory holding `photo_12mp.jpg` and `photo_48mp.jpg`;
 * - `ewmPerfStages` optional comma list of `APPLY,DRAG,CELL,BATCH,48` (default: all).
 *
 * Lines: `EWM_PERF platform=android stage=<s> input=<i> minMs=<x> medMs=<y> n=<n> [p90Ms=<z>]`, and
 * for counts `minCount=<x> medCount=<y> of=<edits> n=<rounds>`.
 *
 * The stores are files of their own next to the app's (same factory, same directory), so the settings
 * of the installed app stay as they are.
 */
@LargeTest
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class SessionAbPerfTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val args: Bundle = InstrumentationRegistry.getArguments()
    private val context = instrumentation.targetContext.applicationContext
    private val resolver = context.contentResolver
    private val ownedRows = ArrayList<Uri>()
    private val sessions = ArrayList<WatermarkSessionViewModel>()

    @Before
    fun dropOldStores() = deleteStores()

    @After
    fun cleanUp() {
        ownedRows.forEach { uri -> runCatching { resolver.delete(uri, null, null) } }
        sessions.forEach { it.viewModelScope.cancel() }
        deleteStores()
    }

    // region edits

    /** One edit at a time, each on an idle store: from the control's callback to the launch state. */
    @Test
    fun a_applyConfig_visible() {
        if (!enabled("APPLY")) return
        applyOneByOne("textSize", { 20f + it * 0.25f }, WatermarkConfigChange::TextSize) { it.textSize }
        // 5..95 %, a step of one: neighbours never share an alpha byte.
        applyOneByOne("alphaPercent", { 5f + it % 91 }, WatermarkConfigChange::AlphaPercent) { it.alpha }
    }

    private fun applyOneByOne(
        input: String,
        value: (Int) -> Float,
        change: (Float) -> WatermarkConfigChange,
        field: (WaterMark) -> Any,
    ) = onMain {
        val session = newSession()
        val ui = uiScope()
        val editor = SessionAbEditor(context, session, ui, PREVIEW_WIDTH) {}
        val samples = ArrayList<Long>()
        var lost = 0
        for (i in 0 until APPLY_WARM_UP + APPLY_SAMPLES) {
            val before = field(session.launchScreenUiStateFlow.value.waterMark)
            val seen = CompletableDeferred<Long>()
            // Unconfined: runs inside the write to the state, on the thread that writes.
            val observer = ui.launch(Dispatchers.Unconfined) {
                session.launchScreenUiStateFlow.collect {
                    if (field(it.waterMark) != before) seen.complete(System.nanoTime())
                }
            }
            val start = System.nanoTime()
            editor.onConfigChange(change(value(i)))
            val end = withTimeoutOrNull(TIMEOUT_MS) { seen.await() }
            observer.cancel()
            if (end == null) lost++ else if (i >= APPLY_WARM_UP) samples += end - start
            delay(APPLY_PAUSE_MS) // the write behind the edit ends, and the next edit finds an idle store
        }
        emit("session.applyConfig.visible", input, samples)
        if (lost > 0) info("lost stage=session.applyConfig.visible input=$input edits=$lost reason=not-visible-in-${TIMEOUT_MS}ms")
        editor.close()
        ui.cancel()
    }

    /** A size slider: one new value per 16 ms. Until the launch state holds it. */
    @Test
    fun b_drag() {
        if (!enabled("DRAG")) return
        drag("session.drag", "textSize_from14", from = 14f, toCell = false)
    }

    /** The same drag, until the preview has the cell of the value. */
    @Test
    fun c_dragToCell() {
        if (!enabled("CELL")) return
        for (from in listOf(14f, 60f)) {
            drag("session.dragToCell", "text_s${from.toInt()}_w$PREVIEW_WIDTH", from, toCell = true)
        }
    }

    private fun drag(stage: String, input: String, from: Float, toCell: Boolean) = onMain {
        SessionAbEditor.clearCells()
        val session = newSession()
        val ui = uiScope()
        var current: Drag? = null
        val editor = SessionAbEditor(context, session, ui, PREVIEW_WIDTH) { shown ->
            if (toCell) current?.saw(shown.textSize)
        }
        if (toCell) {
            // On the main thread and conflated, as the editor collects it.
            ui.launch {
                session.launchScreenUiStateFlow.map { it.waterMark }.distinctUntilChanged().collect(editor::onWaterMark)
            }
        } else {
            ui.launch(Dispatchers.Unconfined) {
                session.launchScreenUiStateFlow.collect { current?.saw(it.waterMark.textSize) }
            }
        }
        val last = ArrayList<Long>()
        val lags = ArrayList<Long>()
        val counts = ArrayList<Int>()
        for (round in -1 until DRAG_ROUNDS) { // round -1 warms up
            // No size comes twice, so no round finds a cell of an earlier one.
            val drag = Drag(FloatArray(DRAG_EDITS) { from + it * 0.05f + (round + 1) * 0.005f })
            current = drag
            val start = System.nanoTime()
            for (i in 0 until DRAG_EDITS) {
                val wait = start + i * DRAG_STEP_NANOS - System.nanoTime()
                if (wait > 0) delay((wait + 999_999) / 1_000_000)
                drag.sentAt[i] = System.nanoTime()
                editor.onConfigChange(WatermarkConfigChange.TextSize(drag.values[i]))
            }
            val ended = withTimeoutOrNull(TIMEOUT_MS) { drag.lastSeen.await() } != null
            delay(DRAG_PAUSE_MS)
            current = null
            if (!ended) {
                info("lost stage=$stage input=$input round=$round reason=last-value-not-seen-in-${TIMEOUT_MS}ms")
            } else if (round >= 0) {
                last += drag.lastLag()
                lags += drag.lags()
                counts += drag.distinct()
            }
        }
        emit("$stage.last", input, last)
        emit("$stage.lag", input, lags)
        if (counts.isNotEmpty()) {
            val sorted = counts.sorted()
            line(
                "EWM_PERF platform=android stage=$stage.distinct input=$input minCount=${sorted.first()} " +
                    "medCount=${sorted[sorted.size / 2]} of=$DRAG_EDITS n=${sorted.size}",
            )
        }
        editor.close()
        ui.cancel()
    }

    /** What was sent and what was seen in one drag. Values ascend, so a higher index is a newer edit. */
    private class Drag(val values: FloatArray) {
        val sentAt = LongArray(values.size)
        val lastSeen = CompletableDeferred<Unit>()
        private val indexOf = values.withIndex().associate { (i, value) -> value to i }
        private val seen = ArrayList<Pair<Int, Long>>()

        /** Called from any thread; a value of no edit of this drag is ignored. */
        fun saw(value: Float) {
            val now = System.nanoTime()
            val index = indexOf[value] ?: return
            synchronized(seen) { seen += index to now }
            if (index == values.lastIndex) lastSeen.complete(Unit)
        }

        fun distinct(): Int = synchronized(seen) { seen.distinctBy { it.first }.size }

        fun lastLag(): Long = lag(values.lastIndex)

        fun lags(): List<Long> = values.indices.map(::lag)

        /** Until the value of edit [i], or that of a newer edit, was seen for the first time. */
        private fun lag(i: Int): Long = synchronized(seen) { seen.first { it.first >= i }.second } - sentAt[i]
    }

    // endregion

    // region export

    @Test
    fun d_export_batch10_12mp() {
        if (!enabled("BATCH")) return
        exportBatch("export.batch10.session", "jpeg_12mp_s14", "photo_12mp.jpg", count = 10)
    }

    /** Last: a low-memory kill here keeps every earlier line. */
    @Test
    fun z_export_batch4_48mp() {
        if (!enabled("48")) return
        exportBatch("export.batch4.session.48mp", "jpeg_48mp_s14", "photo_48mp.jpg", count = 4)
    }

    /** As the save button exports: the Session decides what runs at once, and every size is known. */
    private fun exportBatch(stage: String, input: String, fixture: String, count: Int) {
        val uris = (1..count).map { insertFixture(fixture) ?: return }
        val session = newSession()
        exportAll(session, uris.take(1)) // warms the code paths
        val samples = ArrayList<Long>()
        repeat(3) { sample ->
            val images = photos(uris)
            // A port of its own: the question itself is part of a run and changes the state of the port.
            val planned = SessionAbEditor.maxParallelExports(AndroidExportPipelinePort(appContext = context), images)
            val (nanos, peak) = exportAll(session, uris)
            samples += nanos
            info("parallel stage=$stage sample=$sample planned=${planned ?: "none"} seenAtOnce=$peak")
        }
        emit(stage, input, samples)
    }

    private fun photos(uris: List<Uri>): List<ImageInfo> = uris.map { uri ->
        val (width, height) = probeEncodedSize(resolver, uri)
        check(width > 1 && height > 1) { "no size for $uri" }
        ImageInfo(uri = MediaRef(uri.toString()), width = width, height = height)
    }

    /** The duration, and the most photos that were in progress at the same time. */
    private fun exportAll(session: WatermarkSessionViewModel, uris: List<Uri>): Pair<Long, Int> {
        SessionAbEditor.clearCells()
        val images = photos(uris)
        var peak = 0
        val nanos = runBlocking(Dispatchers.Default) {
            val watcher = launch {
                while (true) {
                    peak = maxOf(peak, images.count { it.jobState is JobState.Ing })
                    delay(10)
                }
            }
            val start = System.nanoTime()
            session.exportAndAwait(images)
            val elapsed = System.nanoTime() - start
            watcher.cancel()
            elapsed
        }
        images.forEach { info ->
            val state = info.jobState
            check(state is JobState.Success) { "session export failed: $state" }
            resolver.delete((state.result.data as MediaRef).value.toUri(), null, null)
        }
        return nanos to peak
    }

    // endregion

    // region harness

    private fun newSession(): WatermarkSessionViewModel {
        fun store(name: String) = createPreferencesDataStore(context, "$STORE_PREFIX${name}_${System.nanoTime()}")
        val preferences = UserConfigRepository(store("user"))
        runBlocking(Dispatchers.Default) {
            preferences.updateFormat(ImageFormat.JPEG)
            preferences.updateCompressLevel(80)
        }
        return WatermarkSessionViewModel(
            WaterMarkRepository(store("watermark"), { WaterMark.default.text }, { WatermarkTileMode.fromStorageId(it) }),
            preferences,
            AndroidExportPipelinePort(appContext = context),
        ).also { sessions += it }
    }

    private fun deleteStores() {
        File(context.filesDir, "datastore").listFiles { file -> file.name.startsWith(STORE_PREFIX) }?.forEach { it.delete() }
    }

    /** The dispatcher of `rememberCoroutineScope`, where the editor runs its queues. */
    private fun uiScope() = CoroutineScope(AndroidUiDispatcher.Main + Job())

    private fun onMain(block: suspend CoroutineScope.() -> Unit) = runBlocking { withContext(Dispatchers.Main, block) }

    private fun emit(stage: String, input: String, nanos: List<Long>) {
        if (nanos.isEmpty()) return
        val sorted = nanos.sorted()
        val mid = sorted.size / 2
        val median = if (sorted.size % 2 == 1) sorted[mid].toDouble() else (sorted[mid - 1] + sorted[mid]) / 2.0
        // Nearest rank; no more than the maximum when there are few samples, so left out there.
        val p90 = if (sorted.size < 20) "" else " p90Ms=%.4f".format(Locale.US, sorted[ceil(sorted.size * 0.9).toInt() - 1] / 1e6)
        line(
            "EWM_PERF platform=android stage=%s input=%s minMs=%.4f medMs=%.4f n=%d"
                .format(Locale.US, stage, input, sorted.first() / 1e6, median / 1e6, sorted.size) + p90,
        )
    }

    private fun info(message: String) = line("EWM_PERF_INFO $message")

    private fun line(text: String) {
        Log.i("EWM_PERF", text)
        instrumentation.sendStatus(2, Bundle().apply { putString("stream", "\n$text") })
    }

    private fun enabled(stage: String): Boolean {
        if (args.getString("ewmPerf") != "1") return false
        val wanted = args.getString("ewmPerfStages")?.split(',')?.map { it.trim() }
        if (wanted != null && stage !in wanted) return false
        if (Build.VERSION.SDK_INT < 29) {
            info("skip stage=$stage reason=needs-api-29-for-scoped-MediaStore-rows")
            return false
        }
        if (!envPrinted) {
            envPrinted = true
            info(
                "env checkout=${SessionAbEditor.CHECKOUT} sdk=${Build.VERSION.SDK_INT} model=${Build.MODEL.replace(' ', '_')} " +
                    "cores=${Runtime.getRuntime().availableProcessors()} buildType=${BuildConfig.BUILD_TYPE} version=${BuildConfig.VERSION_NAME}",
            )
        }
        return true
    }

    private fun insertFixture(name: String): Uri? {
        val dir = args.getString("ewmPerfFixtures")
        val file = dir?.let { File(it, name) }
        if (file == null || !file.canRead()) {
            info("skip fixture=$name reason=not-readable-in-ewmPerfFixtures=$dir")
            return null
        }
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "ewm_perf_src_${System.nanoTime()}_$name")
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/EWMPerf/")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = checkNotNull(resolver.insert(collection, values)).also { ownedRows += it }
        checkNotNull(resolver.openOutputStream(uri)).use { out -> file.inputStream().use { it.copyTo(out) } }
        resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null)
        return uri
    }

    // endregion

    private companion object {
        const val PREVIEW_WIDTH = 1440
        const val APPLY_WARM_UP = 20
        const val APPLY_SAMPLES = 100
        const val APPLY_PAUSE_MS = 60L
        const val DRAG_EDITS = 120
        const val DRAG_STEP_NANOS = 16_000_000L
        const val DRAG_ROUNDS = 5
        const val DRAG_PAUSE_MS = 500L
        const val TIMEOUT_MS = 60_000L
        const val STORE_PREFIX = "ewm_perf_ab_"

        var envPrinted = false
    }
}
