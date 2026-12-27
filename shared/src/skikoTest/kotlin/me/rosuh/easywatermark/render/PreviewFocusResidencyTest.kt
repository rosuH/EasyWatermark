package me.rosuh.easywatermark.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.runTest

/** The focus photo survives its neighbours, and a neighbour that cannot stay is not decoded. */
class PreviewFocusResidencyTest {

    /** The cached value is its own size in bytes. */
    private suspend fun repository(edge: Int): PreviewImageRepository<Long> =
        PreviewImageRepository<Long>(CoroutineScope(SupervisorJob() + Dispatchers.Unconfined), approxBytes = { it })
            .also { it.applyWorkingSetCaps(PreviewWorkingSetBudget.caps(edge, physicalMemoryBytes = 8L shl 30)) }

    private fun source(index: Int, edge: Int) = PreviewKey("/p/$index", edge, PreviewPurpose.SourcePlaceholder)

    private fun fourByThree(edge: Int) = PreviewWorkingSetBudget.estimatedFrameBytes(4000, 3000, edge)

    @Test
    fun pinnedFocus_outlivesNeighbours_onALargePane() = runTest {
        val edge = PreviewResolutionPolicy.BUCKET_3840
        val frame = fourByThree(edge)
        val repo = repository(edge)
        repo.setFocusFromOwner(source(10, edge))
        repo.load(source(10, edge)) { frame }
        for (i in neighborIndices(10, 50)) repo.load(source(i, edge)) { frame }
        assertNotNull(repo.peekCached(source(10, edge)), "a neighbour evicted the photo on screen")
        assertTrue(repo.snapshot().previewBytes <= PreviewWorkingSetBudget.HIGH_MEMORY_JOINT_MAX)

        // The pin follows the focus: the old one is an ordinary entry again.
        repo.setFocusFromOwner(source(20, edge))
        for (i in 20..23) repo.load(source(i, edge)) { frame }
        assertNull(repo.peekCached(source(10, edge)))
        assertNotNull(repo.peekCached(source(20, edge)))
    }

    @Test
    fun pinnedFocus_survivesTheEntryAndJointCaps_butNotAnExplicitDrop() = runTest {
        val repo = repository(720)
        val focus = source(0, 720)
        repo.setFocusFromOwner(focus)
        repo.putForTests(focus, 10L)
        for (i in 1..20) repo.putForTests(source(i, 720), 10L)
        assertNotNull(repo.peekCached(focus))
        assertEquals(6, repo.snapshot().sourcePlaceholderEntries)
        repo.invalidate(focus)
        assertNull(repo.peekCached(focus))
        repo.putForTests(focus, 10L)
        repo.clear()
        assertNull(repo.peekCached(focus))
    }

    @Test
    fun loadIfFits_decodesTheNearestNeighboursOnly() = runTest {
        val edge = PreviewResolutionPolicy.BUCKET_3840
        val frame = fourByThree(edge) // three of them fit
        val repo = repository(edge)
        val focus = source(10, edge)
        repo.setFocusFromOwner(focus)
        // Left over from before the switch, and more recent than the focus.
        repo.putForTests(focus, frame)
        repo.putForTests(source(40, edge), frame)

        val decoded = mutableListOf<Int>()
        val keep = mutableListOf<PreviewKey>()
        for (i in neighborIndices(10, 50)) {
            repo.loadIfFits(source(i, edge), frame, keep) { decoded += i; frame }
            keep += source(i, edge)
        }
        assertEquals(listOf(11, 9), decoded)
        assertEquals(setOf(focus, source(11, edge), source(9, edge)), repo.snapshot().cachedKeys)
        assertEquals(frame, repo.loadIfFits(source(9, edge), frame, emptyList()) { error("cached") })
    }

    @Test
    fun loadIfFits_countsANeighbourThatIsStillDecoding() = runTest {
        val edge = PreviewResolutionPolicy.BUCKET_3840
        val square = PreviewWorkingSetBudget.bytesPerFrame(edge) // two of them fit
        val repo = repository(edge)
        repo.setFocusFromOwner(source(0, edge))
        repo.putForTests(source(0, edge), square)
        val gate = CompletableDeferred<Unit>()
        val near = async(start = CoroutineStart.UNDISPATCHED) {
            repo.loadIfFits(source(1, edge), square, emptyList()) { gate.await(); square }
        }
        assertNull(repo.loadIfFits(source(2, edge), square, listOf(source(1, edge))) { error("must not decode") })
        gate.complete(Unit)
        assertEquals(square, near.await())
    }

    @Test
    fun phone1920_holdsTheWholeWindowOfSquareSources() = runTest {
        val edge = PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX
        val square = PreviewWorkingSetBudget.bytesPerFrame(edge)
        val repo = repository(edge)
        repo.setFocusFromOwner(source(10, edge))
        val window = listOf(10) + neighborIndices(10, 50)
        for (i in window) repo.load(source(i, edge)) { square }
        for (i in window) assertNotNull(repo.peekCached(source(i, edge)), "missing frame $i")
    }
}
