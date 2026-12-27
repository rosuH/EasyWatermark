package me.rosuh.easywatermark.data.repo

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import java.io.File
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode

/** Live edits first, storage behind them; stored edits the other way round. */
class WaterMarkRepositoryLiveConfigTest {

    private val alphaKey = intPreferencesKey(WaterMarkRepository.SP_KEY_ALPHA)
    private val textKey = stringPreferencesKey(WaterMarkRepository.SP_KEY_TEXT)

    private suspend fun eventually(what: String, condition: suspend () -> Boolean) {
        runCatching { withTimeout(5_000) { while (!condition()) delay(2) } }
            .onFailure { throw AssertionError("timed out: $what", it) }
    }

    @Test
    fun liveEdit_isVisibleWhileItsWriteIsStillRunning_andFlushWaitsForTheDisk() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.currentConfig()
        store.writesOpen.value = false

        repo.updateAlpha(300)
        repo.updateDegree(-4f)
        repo.updateTransform(size = 500f, degree = -15f, repeatX = .1f)

        val live = repo.currentConfig()
        assertEquals(255, live.alpha)
        assertEquals(100f, live.textSize)
        assertEquals(345f, live.degree)
        assertEquals(.1f, live.repeatOffsetX)
        assertEquals(live, repo.waterMark.first())
        assertEquals(null, store.stored[alphaKey])

        val flush = async(start = CoroutineStart.UNDISPATCHED) { repo.flush() }
        delay(30)
        assertFalse(flush.isCompleted, "flush must wait for the write")
        store.writesOpen.value = true
        withTimeout(5_000) { flush.await() }
        assertEquals(255, store.stored[alphaKey])
        assertEquals(live, repo.currentConfig())
    }

    @Test
    fun burst_isAFewWrites_andTheLastValueIsStored() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.currentConfig()
        store.writesOpen.value = false
        repo.updateAlpha(1)
        eventually("the first write starts at once") { store.attempts.size == 1 }

        for (alpha in 2..120) repo.updateAlpha(alpha)
        store.writesOpen.value = true
        repo.flush()

        assertEquals(120, store.stored[alphaKey])
        assertTrue(store.attempts.size <= 3, "120 ticks took ${store.attempts.size} writes")
    }

    @Test
    fun storedEdit_changesTheLiveValueOnlyWhenStored_andTakesUnsavedLiveEditsAlong() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.currentConfig()
        store.writesOpen.value = false
        val icon = async(start = CoroutineStart.UNDISPATCHED) { repo.updateIcon(MediaRef("/icons/a.png")) }
        repo.updateAlpha(77)
        delay(30)
        assertFalse(icon.isCompleted, "returned must mean stored")
        assertEquals(MediaRef.Empty, repo.currentConfig().iconUri)

        store.writesOpen.value = true
        withTimeout(5_000) { icon.await() }
        assertEquals(MediaRef("/icons/a.png"), repo.currentConfig().iconUri)
        assertEquals(WatermarkMode.Image, repo.currentConfig().markMode)
        assertEquals(77, repo.currentConfig().alpha)

        // One write holds both the font and a slider edit that had not reached the disk.
        store.failWrites = true
        repo.updateTypeFace(TextTypeface.Bold)
        eventually("the trailing write failed") { store.attempts.last().let { it != store.stored } }
        store.failWrites = false
        repo.updateFontSelection(WatermarkFontRef.System("desktop", "Menlo"), setOf(TextTypeface.Normal, TextTypeface.Bold))
        assertEquals(TextTypeface.Bold, repo.currentConfig().textTypeface, "the font must see the live typeface")
        assertEquals(
            TextTypeface.Bold.serializeKey(),
            store.stored[intPreferencesKey(WaterMarkRepository.SP_KEY_TEXT_TYPEFACE)],
        )
    }

    @Test
    fun failedStoredEdit_throws_andLeavesTheLiveConfig() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        val before = repo.currentConfig()
        store.failWrites = true
        assertFailsWith<IOException> { repo.updateIcon(MediaRef("/icons/gone.png")) }
        assertFailsWith<IOException> { repo.updateText("never stored") }
        assertEquals(before, repo.currentConfig())
    }

    @Test
    fun failedTrailingWrite_keepsTheLiveValue_failsFlush_andIsRetried() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.currentConfig()
        store.failWrites = true
        repo.updateAlpha(10)
        eventually("the write was tried") { store.attempts.isNotEmpty() }
        delay(50)
        assertEquals(1, store.attempts.size, "a failing store is not retried in a loop")
        assertEquals(10, repo.currentConfig().alpha)
        assertFailsWith<IOException> { repo.flush() }
        assertEquals(10, repo.currentConfig().alpha)

        store.failWrites = false
        repo.updateDegree(90f)
        eventually("the next edit stores both") { store.stored[alphaKey] == 10 }
        repo.flush()
        assertEquals(90f, repo.currentConfig().degree)
    }

    @Test
    fun changesFromElsewhere_showUp_exceptForKeysWithAnUnsavedEdit() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.currentConfig()
        store.edit { it[alphaKey] = 40; it[textKey] = "outside" }
        eventually("the outside change shows") { repo.currentConfig().text == "outside" }
        assertEquals(40, repo.currentConfig().alpha)

        store.failWrites = true
        repo.updateAlpha(50)
        eventually("the write was tried") { store.attempts.size == 2 }
        delay(20)
        store.failWrites = false
        store.edit { it[alphaKey] = 60; it[textKey] = "outside again" }
        eventually("the other key shows") { repo.currentConfig().text == "outside again" }
        assertEquals(50, repo.currentConfig().alpha, "the unsaved live edit wins")
        repo.flush()
        assertEquals(50, store.stored[alphaKey])
    }

    @Test
    fun liveEditMadeDuringAStoredWrite_wins() = runBlocking {
        val store = GatedPreferencesStore()
        val repo = store.repository()
        repo.updateMarkMode(WatermarkMode.Image)
        repo.flush()
        store.writesOpen.value = false
        val text = async(start = CoroutineStart.UNDISPATCHED) { repo.updateText("typed") } // implies Text mode
        eventually("the text write runs") { store.attempts.size == 2 }
        repo.updateMarkMode(WatermarkMode.Image)
        store.writesOpen.value = true
        text.await()
        repo.flush()
        assertEquals("typed", repo.currentConfig().text)
        assertEquals(WatermarkMode.Image, repo.currentConfig().markMode)
        assertEquals(1, store.stored[intPreferencesKey(WaterMarkRepository.SP_KEY_WATERMARK_MODE)])
    }

    @Test
    fun firstRead_andFirstEdit_waitForTheStore() = runBlocking {
        val store = GatedPreferencesStore(preferencesOf(textKey to "migrated"))
        store.readsOpen.value = false
        val repo = store.repository()
        val first = async(start = CoroutineStart.UNDISPATCHED) { repo.waterMark.first() }
        val edit = async(start = CoroutineStart.UNDISPATCHED) { repo.updateAlpha(5) }
        delay(30)
        assertFalse(first.isCompleted || edit.isCompleted)
        store.readsOpen.value = true
        assertEquals("migrated", withTimeout(5_000) { first.await() }.text)
        withTimeout(5_000) { edit.await() }
        assertEquals(5, repo.currentConfig().alpha)
        assertEquals("migrated", repo.currentConfig().text)
    }

    @Test
    fun realStore_hasEveryEditAfterFlush() = runBlocking {
        val dir = File("build/tmp-live-config-${System.nanoTime()}")
        try {
            val dataStore = createWaterMarkDataStore(dir)
            val repo = WaterMarkRepository(dataStore, { "EasyWatermark" }, { WatermarkTileMode.fromStorageId(it) })
            for (alpha in 1..100) repo.updateAlpha(alpha)
            repo.updateColor(0xFF112233.toInt())
            repo.flush()
            val onDisk = dataStore.data.first()
            assertEquals(100, onDisk[alphaKey])
            assertEquals(0xFF112233.toInt(), onDisk[intPreferencesKey(WaterMarkRepository.SP_KEY_TEXT_COLOR)])
        } finally {
            dir.deleteRecursively()
        }
        Unit
    }
}
