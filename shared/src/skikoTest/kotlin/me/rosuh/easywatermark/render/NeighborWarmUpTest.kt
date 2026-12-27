package me.rosuh.easywatermark.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef

class NeighborWarmUpTest {

    private val edge = PreviewResolutionPolicy.BUCKET_1920
    private val photos = List(20) { ImageInfoUi(MediaRef("/p/$it"), width = 4000, height = 3000) }

    private suspend fun repository(edge: Int = this.edge) =
        PreviewImageRepository<Long>(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), approxBytes = { it })
            .also { it.applyWorkingSetCaps(PreviewWorkingSetBudget.caps(edge, physicalMemoryBytes = 8L shl 30)) }

    private fun source(index: Int, edge: Int = this.edge) =
        PreviewKey("/p/$index", edge, PreviewPurpose.SourcePlaceholder)

    private fun ImageInfoUi.index() = uri.value.substringAfterLast('/').toInt()

    @Test
    fun decodesTheMissingNeighbours_nearestFirst_oneAtATime() = runTest {
        val repo = repository()
        repo.putForTests(source(10), 1L)
        repo.putForTests(source(9), 1L)
        val gates = List(photos.size) { CompletableDeferred<Unit>() }
        val started = mutableListOf<Int>()
        val warm = launch(start = CoroutineStart.UNDISPATCHED) {
            repo.warmNeighbors(source(10), photos, { true }) { started += it.index(); gates[it.index()].await(); 1L }
        }
        assertEquals(listOf(11), started)
        for (i in listOf(11, 12, 8)) {
            assertEquals(i, started.last())
            gates[i].complete(Unit)
            repeat(3) { yield() }
        }
        warm.join()
        assertEquals(listOf(11, 12, 8), started)
        assertEquals((8..12).map { source(it) }.toSet(), repo.snapshot().cachedKeys)
        repo.warmNeighbors(source(10), photos, { true }) { error("everything is cached") }
    }

    @Test
    fun onALargePane_onlyWhatFitsIsDecoded_andTheFocusStays() = runTest {
        val large = PreviewResolutionPolicy.BUCKET_3840
        val repo = repository(large)
        val frame = PreviewWorkingSetBudget.estimatedFrameBytes(4000, 3000, large) // three fit
        repo.putForTests(source(10, large), frame)
        repo.putForTests(source(3, large), frame)
        val decoded = mutableListOf<Int>()
        repo.warmNeighbors(source(10, large), photos, { true }) { decoded += it.index(); frame }
        assertEquals(listOf(11, 9), decoded)
        assertNotNull(repo.peekCached(source(10, large)))
    }

    /** Android samples by a power of two, so its frames are larger than the size bucket says. */
    @Test
    fun aDecoderThatReturnsLargerFrames_keepsTheNearestNeighbours() = runTest {
        val repo = repository()
        val frame = 2142L * 2856 * 4 // 4284 x 5712, sampled by 2: three fit
        repo.putForTests(source(10), frame)
        val decoded = mutableListOf<Int>()
        repo.warmNeighbors(source(10), photos, { true }, estimatedBytes = { frame }) { decoded += it.index(); frame }
        assertEquals(listOf(11, 9), decoded)
        assertEquals((9..11).map { source(it) }.toSet(), repo.snapshot().cachedKeys)
    }

    @Test
    fun aNewFocus_endsTheWarmUp_andKeepsItsPin() = runTest {
        val repo = repository()
        var focus = 10
        val decoded = mutableListOf<Int>()
        repo.warmNeighbors(source(10), photos, { focus == 10 }) {
            decoded += it.index()
            focus = 15
            repo.setFocusFromOwner(source(15))
            1L
        }
        assertEquals(listOf(11), decoded)

        // Started late, for the photo the user has already left.
        repo.warmNeighbors(source(10), photos, { focus == 10 }) { error("must not decode") }
        repo.putForTests(source(15), 1L)
        for (i in 0..8) repo.putForTests(source(i), 1L)
        assertNotNull(repo.peekCached(source(15)), "an old warm-up took the pin")
    }

    @Test
    fun aBadPhoto_isSkipped() = runTest {
        val repo = repository()
        val list = photos.toMutableList().also { it[9] = ImageInfoUi(MediaRef("")) }
        val asked = mutableListOf<Int>()
        repo.warmNeighbors(source(10), list, { true }) {
            asked += it.index()
            when (it.index()) {
                11 -> error("broken file")
                12 -> null
                else -> 1L
            }
        }
        assertEquals(listOf(11, 12, 8), asked)
        assertEquals(setOf(source(8)), repo.snapshot().cachedKeys)
    }

    @Test
    fun anInvalidatedDecode_doesNotEndTheWarmUp_butTheCallersCancelDoes() = runTest {
        val repo = repository()
        val asked = mutableListOf<Int>()
        repo.warmNeighbors(source(10), photos, { true }) {
            asked += it.index()
            if (it.index() == 11) repo.invalidate(source(11))
            1L
        }
        assertEquals(listOf(11, 9, 12, 8), asked)
        assertNull(repo.peekCached(source(11)))

        asked.clear()
        repo.clear()
        val gate = CompletableDeferred<Unit>()
        val warm = launch(start = CoroutineStart.UNDISPATCHED) {
            repo.warmNeighbors(source(10), photos, { true }) { asked += it.index(); gate.await(); 1L }
        }
        warm.cancel()
        gate.complete(Unit)
        warm.join()
        assertTrue(warm.isCancelled)
        assertEquals(listOf(11), asked)
    }

    @Test
    fun aFocusOutsideTheList_orAClosedRepository_decodesNothing() = runTest {
        val repo = repository()
        repo.warmNeighbors(source(99), photos, { true }) { error("no neighbours") }
        repo.close()
        repo.warmNeighbors(source(10), photos, { true }) { error("closed") }
    }
}
