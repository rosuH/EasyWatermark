package me.rosuh.easywatermark.session

import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.repo.GatedPreferencesStore
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.ui.LaunchScreenUiState

/** A selection made on the main thread is on screen in the same frame, and intents keep their order. */
class SelectInFrameTest {

    private val dir = File("build/tmp-select-${System.nanoTime()}").apply { mkdirs() }
    private val store = GatedPreferencesStore()
    private val session = WatermarkSessionViewModel(
        waterMarkRepo = store.repository(),
        userConfigRepo = UserConfigRepository(createUserConfigDataStore(dir)),
    )
    private val launchState get() = session.launchScreenUiStateFlow.value
    private val current: String? get() = launchState.curImageInfo?.uri?.value

    @AfterTest
    fun cleanUp() {
        store.writesOpen.value = true
        dir.deleteRecursively()
    }

    private suspend fun eventually(what: String, condition: () -> Boolean) {
        runCatching { withTimeout(5_000) { while (!condition()) delay(2) } }
            .onFailure { throw AssertionError("timed out: $what (current=$current)", it) }
    }

    /** The first config is published under the session lock; wait for it so that nothing is pending. */
    private suspend fun enterEditorWith(vararg paths: String) {
        eventually("the initial config") { launchState.waterMark.text == "EasyWatermark" }
        session.dispatchAndAwait(AppIntent.EnterEditor(paths.map { ImageInfo(MediaRef(it)) }))
        delay(20)
    }

    @Test
    fun selectFromMain_isPublishedWhenTheCallReturns() = runBlocking {
        enterEditorWith("/a", "/b", "/c")
        withContext(Dispatchers.Main) {
            session.selectImage(MediaRef("/b"))
            assertEquals("/b", current)
            session.dispatch(AppIntent.SelectCurrent(MediaRef("/c")))
            assertEquals("/c", current)
            session.selectImage(MediaRef("/gone"))
            assertEquals("/c", current, "an unknown photo changes nothing")
            // Inside an immediate block the dispatcher queues nested ones; the selection must not wait.
            launch(Dispatchers.Main.immediate) {
                session.selectImage(MediaRef("/a"))
                assertEquals("/a", current)
            }.join()
            val awaited = async(start = CoroutineStart.UNDISPATCHED) {
                session.dispatchAndAwait(AppIntent.SelectCurrent(MediaRef("/b")))
            }
            assertEquals("/b", current)
            awaited.await()
        }
    }

    @Test
    fun selectRightAfterEnteringTheEditor_findsThePhoto() = runBlocking {
        enterEditorWith("/a", "/b")
        withContext(Dispatchers.Main) {
            // As MainViewModel does when a photo is removed.
            session.enterEditor(listOf(ImageInfo(MediaRef("/x")), ImageInfo(MediaRef("/y"))))
            session.selectImage(MediaRef("/y"))
            assertEquals("/y", current)
            session.onBackPressed()
            assertEquals(LaunchScreenUiState.Launch, launchState.uiState)
        }
    }

    @Test
    fun whileTheSessionIsBusy_intentsWait_andApplyInCallOrder() = runBlocking {
        enterEditorWith("/a", "/b", "/c")
        store.writesOpen.value = false
        // A guarded stored edit holds the session until the store has it (F16).
        val edit = launch(Dispatchers.Default) {
            session.applyConfigIf({ true }, WatermarkConfigChange.Icon(MediaRef("/icon")))
        }
        eventually("the pending write") { store.attempts.isNotEmpty() }
        val seen = CopyOnWriteArrayList<String?>()
        val collector = launch(Dispatchers.Unconfined) {
            session.launchScreenUiStateFlow.collect { state ->
                state.curImageInfo?.uri?.value.let { if (seen.lastOrNull() != it) seen += it }
            }
        }
        withContext(Dispatchers.Main) {
            session.selectImage(MediaRef("/b"))
            session.enterEditor(listOf(ImageInfo(MediaRef("/x")), ImageInfo(MediaRef("/y"))))
            session.selectImage(MediaRef("/y"))
            assertEquals("/a", current, "nothing is published past the guarded edit")
        }
        store.writesOpen.value = true
        eventually("the last selection") { current == "/y" }
        edit.join()
        collector.cancel()
        assertEquals(listOf<String?>("/a", "/b", "/x", "/y"), seen.toList())
    }

    @Test
    fun intentsFromAnotherThread_applyInCallOrder() = runBlocking {
        enterEditorWith("/a", "/b", "/c")
        repeat(50) { round ->
            withContext(Dispatchers.Default) {
                session.selectImage(MediaRef("/b"))
                session.selectImage(MediaRef("/c"))
                session.enterEditor(listOf(ImageInfo(MediaRef("/$round")), ImageInfo(MediaRef("/last$round"))))
                session.selectImage(MediaRef("/last$round"))
            }
            eventually("round $round") { current == "/last$round" }
        }
    }
}
