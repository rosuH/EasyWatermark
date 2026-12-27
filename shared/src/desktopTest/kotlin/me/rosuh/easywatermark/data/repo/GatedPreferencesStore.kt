package me.rosuh.easywatermark.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import java.io.IOException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.rosuh.easywatermark.data.model.WatermarkTileMode

/** In-memory store whose reads and writes a test can hold back, and whose writes can fail. */
internal class GatedPreferencesStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
    private val content = MutableStateFlow(initial)
    private val mutex = Mutex()

    /** While false, reads (or writes) wait. */
    val readsOpen = MutableStateFlow(true)
    val writesOpen = MutableStateFlow(true)

    @Volatile
    var failWrites = false

    /** Every state a write tried to store, before the gate. */
    val attempts = CopyOnWriteArrayList<Preferences>()
    val stored: Preferences get() = content.value

    override val data: Flow<Preferences> = flow {
        readsOpen.first { it }
        emitAll(content)
    }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        mutex.withLock {
            val next = transform(content.value)
            attempts += next
            writesOpen.first { it }
            if (failWrites) throw IOException("disk full")
            content.value = next
            next
        }

    fun repository() = WaterMarkRepository(
        dataStore = this,
        defaultTextProvider = { "EasyWatermark" },
        tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
    )
}
