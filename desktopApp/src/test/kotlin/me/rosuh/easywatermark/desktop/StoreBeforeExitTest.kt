package me.rosuh.easywatermark.desktop

import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** The last edits reach the disk before the process ends, but no disk can keep the app open. */
class StoreBeforeExitTest {

    @Test
    fun waitsForTheEditsToBeStored() = runBlocking {
        var stored = false
        storeBeforeExit {
            delay(50)
            stored = true
        }
        assertTrue(stored)
    }

    @Test
    fun aFailingOrHangingDisk_doesNotStopTheExit() = runBlocking {
        withTimeout(5_000) {
            storeBeforeExit { throw IOException("disk full") }
            storeBeforeExit(limitMs = 50) { awaitCancellation() }
        }
    }
}
