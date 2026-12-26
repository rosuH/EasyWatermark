package me.rosuh.easywatermark.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DraftRenderConflatorSequentialTest {

    @Test
    fun sequentialDraftSamples_eachRender_whenWorkerIsFree() = runTest {
        withContext(Dispatchers.Default) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
            val rendered = Channel<Int>(Channel.UNLIMITED)
            val conflator = DraftRenderConflator<Int>(scope) { rendered.send(it) }
            try {
                for (sample in 1..3) {
                    conflator.submit(sample)
                    assertEquals(sample, withTimeout(10_000) { rendered.receive() })
                }
                assertTrue(rendered.tryReceive().isFailure, "each sample renders once")
            } finally {
                conflator.close()
            }
        }
    }
}
