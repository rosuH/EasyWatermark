package me.rosuh.easywatermark.data.repo

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.IOException

/**
 * The live preferences of one [DataStore]: its newest known snapshot with the edits that are not
 * stored yet on top.
 *
 * - [editLive] changes the live value at once; a trailing write stores it (one write in flight,
 *   then the newest state, so a drag is a few writes). A failed trailing write keeps its edits,
 *   and the next edit or [flush] writes them again.
 * - [editStored] writes through first (with any unsaved live edits) and changes the live value
 *   only after the store took it.
 * - A store change from elsewhere shows up, except for keys with an unsaved live edit.
 */
internal class LiveWatermarkPreferences(private val dataStore: DataStore<Preferences>) {

    /** One key's new value. Compared by identity: a later edit to the same value is another edit. */
    class Edit<T>(private val key: Preferences.Key<T>, private val value: T) {
        val target: Preferences.Key<*> get() = key

        fun writeTo(preferences: MutablePreferences) {
            preferences[key] = value
        }
    }

    private class State(
        val stored: Preferences,
        val unsaved: Map<Preferences.Key<*>, Edit<*>> = emptyMap(),
    ) {
        fun live(): Preferences {
            if (unsaved.isEmpty()) return stored
            return stored.toMutablePreferences().also { live ->
                unsaved.values.forEach { it.writeTo(live) }
            }
        }
    }

    /** Null until the store was read once. */
    private val state = MutableStateFlow<State?>(null)

    /**
     * Held by every store write and by every re-read of a loaded store, so a snapshot older than
     * our own last write can never replace a newer one.
     */
    private val storeMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writing = MutableStateFlow(false)
    private val observing = MutableStateFlow(false)

    val data: Flow<Preferences> = flow {
        awaitLoaded()
        emitAll(state.filterNotNull().map { it.live() })
    }

    /** The live preferences; suspends only while the store has not been read yet. */
    suspend fun current(): Preferences = awaitLoaded().live()

    /** Applies [edits] together; suspends only while the store has not been read yet. */
    suspend fun editLive(vararg edits: Edit<*>) {
        awaitLoaded()
        state.update { current ->
            State(current!!.stored, current.unsaved + edits.associateBy { it.target })
        }
        startTrailingWrite()
    }

    /** Returns when [transform] is stored; it runs against the live preferences. Throws on failure. */
    suspend fun editStored(transform: (MutablePreferences) -> Unit) {
        storeMutex.withLock { writeUnsavedAnd(transform) }
    }

    /** Returns when every edit made before the call is stored. Throws when the store refuses it. */
    suspend fun flush() {
        storeMutex.withLock {
            if (unsaved().isNotEmpty()) writeUnsavedAnd()
        }
    }

    private suspend fun awaitLoaded(): State {
        observeStore()
        state.value?.let { return it }
        // Outside storeMutex: a slow first reader must not hold back the others.
        val stored = readStore()
        state.compareAndSet(null, State(stored))
        return state.value!!
    }

    private suspend fun readStore(): Preferences = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .first()

    /** Keeps [State.stored] in step with changes that did not come from here. */
    private fun observeStore() {
        if (!observing.compareAndSet(expect = false, update = true)) return
        // Undispatched: it subscribes before the first read, so no change falls between the two.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                dataStore.data.collect { emitted ->
                    if (state.compareAndSet(null, State(emitted))) return@collect
                    if (emitted == state.value!!.stored) return@collect
                    storeMutex.withLock {
                        val stored = dataStore.data.first()
                        state.update { State(stored, it!!.unsaved) }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The first read reports a broken store to its caller; the next read observes again.
            } finally {
                observing.value = false
            }
        }
    }

    private fun unsaved(): Map<Preferences.Key<*>, Edit<*>> = state.value?.unsaved.orEmpty()

    private fun startTrailingWrite() {
        if (!writing.compareAndSet(expect = false, update = true)) return
        scope.launch {
            var attempted: Map<Preferences.Key<*>, Edit<*>>? = null
            while (true) {
                val pending = unsaved()
                if (pending.isEmpty() || pending === attempted) {
                    writing.value = false
                    // An edit between the check and the release found the writer still running.
                    if (unsaved() === pending) return@launch
                    if (!writing.compareAndSet(expect = false, update = true)) return@launch
                    continue
                }
                attempted = pending
                try {
                    flush()
                } catch (e: CancellationException) {
                    writing.value = false
                    throw e
                } catch (_: Exception) {
                    // The edits stay unsaved and live; see the class doc for the retry.
                }
            }
        }
    }

    /** Call with [storeMutex] held. */
    private suspend fun writeUnsavedAnd(transform: (MutablePreferences) -> Unit = {}) {
        var written = emptyMap<Preferences.Key<*>, Edit<*>>()
        val stored = dataStore.edit { preferences ->
            written = unsaved()
            written.values.forEach { it.writeTo(preferences) }
            transform(preferences)
        }
        state.update { current ->
            State(stored, current?.unsaved.orEmpty().filter { (key, edit) -> written[key] !== edit })
        }
    }
}
