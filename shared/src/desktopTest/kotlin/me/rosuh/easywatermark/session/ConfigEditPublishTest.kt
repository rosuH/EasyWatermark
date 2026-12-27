package me.rosuh.easywatermark.session

import java.io.File
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository

/** Config edits reach the launch state at once, in call order, and never go back. */
class ConfigEditPublishTest {

    private val dir = File("build/tmp-config-publish-${System.nanoTime()}").apply { mkdirs() }
    private val store = GatedPreferencesStore()
    private val repo = store.repository()
    private val exportedConfigs = CopyOnWriteArrayList<WaterMark>()
    private val session = WatermarkSessionViewModel(
        waterMarkRepo = repo,
        userConfigRepo = UserConfigRepository(createUserConfigDataStore(dir)),
        exportPipeline = ExportPipelinePort { _, config, _ ->
            exportedConfigs += config
            ExportOutcome.success(ExportedMedia(MediaRef("/out"), 1, 1, ImageFormat.JPEG, 1L))
        },
    )
    private val shown: WaterMark get() = session.launchScreenUiStateFlow.value.waterMark

    @AfterTest
    fun cleanUp() {
        store.writesOpen.value = true
        dir.deleteRecursively()
    }

    private suspend fun eventually(what: String, condition: () -> Boolean) {
        runCatching { withTimeout(5_000) { while (!condition()) delay(2) } }
            .onFailure { throw AssertionError("timed out: $what (shown=$shown)", it) }
    }

    private suspend fun awaitInitialSync() = eventually("the initial config") { shown.text == "EasyWatermark" }

    @Test
    fun liveEditFromMain_isInTheLaunchStateWhenTheCallReturns() = runBlocking {
        awaitInitialSync()
        store.writesOpen.value = false
        withContext(Dispatchers.Main) {
            for (size in 20..60) {
                session.applyConfig(WatermarkConfigChange.TextSize(size.toFloat()))
                assertEquals(size.toFloat(), shown.textSize)
            }
            session.dispatch(AppIntent.ApplyConfig(WatermarkConfigChange.Degree(33f)))
            assertEquals(33f, shown.degree)
            session.applyTextStyle(TextPaintStyle.Stroke)
            assertEquals(TextPaintStyle.Stroke, shown.textStyle)
            // Inside an immediate block the dispatcher queues nested ones; the edit must not wait.
            launch(Dispatchers.Main.immediate) {
                session.applyConfig(WatermarkConfigChange.HorizontalGap(7))
                assertEquals(7, shown.hGap)
            }.join()
        }
    }

    @Test
    fun awaitedEdits_returnAfterLivePublish_orAfterTheStoredWrite() = runBlocking {
        awaitInitialSync()
        store.writesOpen.value = false
        withTimeout(5_000) {
            session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.TextSize(41f)))
            assertEquals(41f, shown.textSize)
            val committed = session.applyConfigIf({ true }, WatermarkConfigChange.Color(0xFF00FF00.toInt()))
            assertEquals(shown, committed)
            assertEquals(0xFF00FF00.toInt(), shown.textColor)
            assertNull(session.applyConfigIf({ false }, WatermarkConfigChange.Color(1)))
            assertEquals(0xFF00FF00.toInt(), shown.textColor)
        }
        val text = async(start = CoroutineStart.UNDISPATCHED) {
            session.dispatchAndAwait(AppIntent.ApplyConfig(WatermarkConfigChange.Text("stored first")))
        }
        delay(30)
        assertFalse(text.isCompleted)
        assertEquals("EasyWatermark", shown.text)
        store.writesOpen.value = true
        withTimeout(5_000) { text.await() }
        assertEquals("stored first", shown.text)
        assertEquals(41f, shown.textSize)
    }

    @Test
    fun failedStoredEdit_reachesTheCaller_andTheNextEditStillApplies() = runBlocking {
        awaitInitialSync()
        store.failWrites = true
        assertFailsWith<IOException> {
            session.applyConfigIf({ true }, WatermarkConfigChange.Icon(MediaRef("/icons/x.png")))
        }
        assertEquals(MediaRef.Empty, shown.iconUri)
        store.failWrites = false
        withContext(Dispatchers.Main) {
            session.applyConfig(WatermarkConfigChange.TextSize(12f))
            assertEquals(12f, shown.textSize)
        }
    }

    @Test
    fun editsAcrossAPendingStoredEdit_applyInCallOrder() = runBlocking {
        awaitInitialSync()
        store.writesOpen.value = false
        withContext(Dispatchers.Main) {
            session.applyConfig(WatermarkConfigChange.Text("typed")) // also switches to Text mode
            session.applyConfig(WatermarkConfigChange.MarkMode(WatermarkMode.Image))
            session.applyConfig(WatermarkConfigChange.TextSize(20f))
            session.applyConfig(WatermarkConfigChange.TextSize(21f))
            session.applyConfig(WatermarkConfigChange.Text("typed again"))
            session.applyConfig(WatermarkConfigChange.TextSize(22f))
            assertEquals("EasyWatermark", shown.text)
        }
        delay(30)
        assertNotEquals(22f, shown.textSize, "a later edit must not overtake the pending one")
        store.writesOpen.value = true
        session.flushConfig()
        assertEquals("typed again", shown.text)
        assertEquals(WatermarkMode.Text, shown.markMode)
        assertEquals(22f, shown.textSize)
        assertEquals(shown, repo.currentConfig())
        assertTrue(store.attempts.last().asMap().values.containsAll(listOf<Any>("typed again", 22f)))
    }

    @Test
    fun burst_neverShowsAnOlderValueAfterANewerOne() = runBlocking {
        awaitInitialSync()
        val seen = CopyOnWriteArrayList<Float>()
        val collector = launch(Dispatchers.Default) {
            session.launchScreenUiStateFlow.collect { seen += it.waterMark.textSize }
        }
        // Off the main thread too: one caller's edits keep their order.
        withContext(Dispatchers.Default) {
            for (size in 15..99) session.applyConfig(WatermarkConfigChange.TextSize(size.toFloat()))
        }
        session.flushConfig()
        assertEquals(99f, shown.textSize)
        delay(100)
        collector.cancel()
        assertEquals(seen.sorted(), seen.toList())
        assertEquals(99f, shown.textSize)
    }

    @Test
    fun anEditLeavesTheExportedPhotosAlone_andItsEchoLeavesALaterExportAlone() = runBlocking {
        awaitInitialSync()
        session.dispatchAndAwait(AppIntent.EnterEditor(listOf(ImageInfo(MediaRef("/a")))))
        val photos = session.launchScreenUiStateFlow.value.selectedImageList
        session.exportAndAwait(photos)
        assertIs<JobState.Success>(photos.single().jobState)

        store.writesOpen.value = false
        withContext(Dispatchers.Main) {
            session.applyConfig(WatermarkConfigChange.TextSize(50f))
            // Only the run says that the result is out of date: iOS may still be saving the photos.
            assertTrue(session.exportJobState.value.isFinished)
            assertIs<JobState.Success>(photos.single().jobState)
            assertFalse(session.exportRun.value!!.matches(shown, photos))
        }
        withTimeout(5_000) { session.exportAndAwait(photos) }
        assertEquals(2, exportedConfigs.size, "the photo is exported again")
        assertEquals(50f, exportedConfigs.last().textSize, "export must use the config on screen")
        assertTrue(session.exportRun.value!!.matches(shown, photos))

        store.writesOpen.value = true
        repo.flush()
        delay(100)
        assertTrue(session.exportJobState.value.isFinished, "the stored echo is not another edit")
        assertIs<JobState.Success>(photos.single().jobState)

        withContext(Dispatchers.Main) { session.applyConfig(WatermarkConfigChange.TextSize(50f)) }
        assertTrue(session.exportJobState.value.isFinished, "the same value changes nothing")
        assertTrue(session.exportRun.value!!.matches(shown, photos))
    }

    @Test
    fun anEditTakenBack_makesTheResultCountAgain() = runBlocking {
        awaitInitialSync()
        session.dispatchAndAwait(AppIntent.EnterEditor(listOf(ImageInfo(MediaRef("/a")))))
        val photos = session.launchScreenUiStateFlow.value.selectedImageList
        session.exportAndAwait(photos)
        store.writesOpen.value = false
        withContext(Dispatchers.Main) {
            val exported = shown.textSize
            session.applyConfig(WatermarkConfigChange.TextSize(exported + 1f))
            assertFalse(session.exportRun.value!!.matches(shown, photos))
            session.applyConfig(WatermarkConfigChange.TextSize(exported))
            assertTrue(session.exportRun.value!!.matches(shown, photos))
        }
        withTimeout(5_000) { session.exportAndAwait(photos) }
        assertEquals(1, exportedConfigs.size, "nothing changed since: the photo is not exported twice")
        assertEquals(1, session.exportJobState.value.successCount)
    }

    @Test
    fun theFirstLoadOfTheStore_isNotAnEdit() = runBlocking {
        val slowStore = GatedPreferencesStore().apply { readsOpen.value = false }
        val slow = WatermarkSessionViewModel(
            waterMarkRepo = slowStore.repository(),
            userConfigRepo = UserConfigRepository(createUserConfigDataStore(File(dir, "slow"))),
        )
        slow.markExportFinished(1, 1)
        slowStore.readsOpen.value = true
        eventually("the initial config") { slow.launchScreenUiStateFlow.value.waterMark.text == "EasyWatermark" }
        assertTrue(slow.exportJobState.value.isFinished)
    }

    @Test
    fun repositoryEditOutsideTheSession_isPublished_andLeavesTheExportStatus() = runBlocking {
        awaitInitialSync()
        session.markExportFinished(1, 1)
        repo.toggleBounds(true)
        eventually("the bounds") { shown.enableBounds }
        assertTrue(session.exportJobState.value.isFinished)
    }

    @Test
    fun enteringTheEditorWithAConfigReadBeforeAnEdit_keepsTheEdit() = runBlocking {
        awaitInitialSync()
        withContext(Dispatchers.Main) {
            val readBefore = shown
            session.enterEditor(listOf(ImageInfo(MediaRef("/a"))), waterMark = readBefore)
            session.applyConfig(WatermarkConfigChange.TextSize(77f))
        }
        eventually("the editor") { session.launchScreenUiStateFlow.value.selectedImageList.isNotEmpty() }
        assertEquals(77f, shown.textSize)
    }
}
