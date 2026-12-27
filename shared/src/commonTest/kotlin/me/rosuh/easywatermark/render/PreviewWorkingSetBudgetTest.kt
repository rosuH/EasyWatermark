package me.rosuh.easywatermark.render

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PreviewWorkingSetBudgetTest {

    private val eightGib = 8L shl 30
    private val threeGib = 3L shl 30

    @Test
    fun bytesPerFrame_isWorstCaseSquareArgb_notFourByThree() {
        assertEquals(
            1920L * 1920L * 4L,
            PreviewWorkingSetBudget.bytesPerFrame(PreviewResolutionPolicy.BUCKET_1920),
        )
        assertEquals(
            720L * 720L * 4L,
            PreviewWorkingSetBudget.bytesPerFrame(PreviewResolutionPolicy.BUCKET_720),
        )
    }

    @Test
    fun bytesPerFrame_coversEveryAspectRatio_soTheFenceCannotUnderCount() {
        val edge = PreviewResolutionPolicy.BUCKET_1920
        val fence = PreviewWorkingSetBudget.bytesPerFrame(edge)
        // Long edge fixed at `edge`; short edge varies with aspect. The old 3:4 model sat at 0.75
        // and under-counted everything at or above 1:1, which is what silently held 3 frames.
        for (shortEdgeRatio in listOf(0.5, 0.75, 0.8, 1.0)) {
            val actual = edge.toLong() * (edge * shortEdgeRatio).toLong() * 4L
            assertTrue(
                actual <= fence,
                "aspect $shortEdgeRatio frame ($actual B) must not exceed the fence ($fence B)",
            )
        }
    }

    /**
     * Source has the bytes that Watermarked no longer uses: six square frames at the phone 1920
     * cap fit under the unchanged 128 MiB ceiling, four under the 64 MiB one.
     */
    @Test
    fun squareSources_atPhone1920_useTheJointWithoutRaisingItsCeiling() {
        val edge = PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX
        val squareFrame = PreviewWorkingSetBudget.bytesPerFrame(edge)

        val high = PreviewWorkingSetBudget.caps(edge, eightGib)
        assertEquals(high.sourceEntriesMax * squareFrame, high.sourceBytesMax)
        assertEquals(128L * 1024 * 1024, PreviewWorkingSetBudget.HIGH_MEMORY_JOINT_MAX)
        assertEquals(PreviewWorkingSetBudget.HIGH_MEMORY_JOINT_MAX, high.jointBytesMax)

        val low = PreviewWorkingSetBudget.caps(edge, threeGib)
        assertEquals(64L * 1024 * 1024, PreviewWorkingSetBudget.LOW_MEMORY_JOINT_MAX)
        assertEquals(PreviewWorkingSetBudget.LOW_MEMORY_JOINT_MAX, low.jointBytesMax)
        assertEquals(PreviewWorkingSetBudget.LOW_MEMORY_JOINT_MAX, low.sourceBytesMax)
        assertEquals(4, (low.sourceBytesMax / squareFrame).toInt())
    }

    /** The table in the [PreviewWorkingSetBudget] KDoc. */
    @Test
    fun residentSourceFrames_perLongEdge() {
        fun frames(edge: Int, memory: Long, width: Int, height: Int): Int {
            val caps = PreviewWorkingSetBudget.caps(edge, memory)
            val frame = PreviewWorkingSetBudget.estimatedFrameBytes(width, height, edge)
            return minOf(caps.sourceEntriesMax, (caps.sourceBytesMax / frame).toInt())
        }
        val expected = mapOf(
            1920 to listOf(6, 6, 6, 4),
            2560 to listOf(6, 5, 3, 2),
            3840 to listOf(3, 2, 1, 1),
        )
        for ((edge, row) in expected) {
            val actual = listOf(
                frames(edge, eightGib, 8000, 6000),
                frames(edge, eightGib, 8000, 8000),
                frames(edge, threeGib, 8000, 6000),
                frames(edge, threeGib, 8000, 8000),
            )
            assertEquals(row, actual, "long edge $edge")
        }
    }

    @Test
    fun estimatedFrameBytes_followsAspect_neverUpscales_andAssumesTheWorstWhenUnknown() {
        assertEquals(1920L * 1440 * 4, PreviewWorkingSetBudget.estimatedFrameBytes(4000, 3000, 1920))
        assertEquals(1920L * 1440 * 4, PreviewWorkingSetBudget.estimatedFrameBytes(3000, 4000, 1920))
        assertEquals(800L * 600 * 4, PreviewWorkingSetBudget.estimatedFrameBytes(800, 600, 1920))
        assertEquals(1920L * 1920 * 4, PreviewWorkingSetBudget.estimatedFrameBytes(1, 1, 1920))
        assertEquals(1920L * 1 * 4, PreviewWorkingSetBudget.estimatedFrameBytes(100_000, 2, 1920))
    }

    @Test
    fun caps_neverExceedTheCeiling_andSplitTheJointExactly() {
        for (memory in listOf(threeGib, eightGib)) {
            val ceiling = if (memory == threeGib) {
                PreviewWorkingSetBudget.LOW_MEMORY_JOINT_MAX
            } else {
                PreviewWorkingSetBudget.HIGH_MEMORY_JOINT_MAX
            }
            for (edge in listOf(1, 720, 1080, 1440, 1920, 2560, 3840)) {
                val caps = PreviewWorkingSetBudget.caps(edge, memory)
                assertTrue(caps.jointBytesMax <= ceiling, "edge $edge: ${caps.jointBytesMax}")
                assertEquals(caps.jointBytesMax, caps.sourceBytesMax + caps.watermarkedBytesMax)
                assertTrue(caps.watermarkedBytesMax >= 0L)
            }
        }
    }

    @Test
    fun entryCaps_areTheWorkingSetControl() {
        val caps = PreviewWorkingSetBudget.caps(
            PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX,
            eightGib,
        )
        assertEquals(
            PreviewWorkingSetBudget.WORKING_SET_FRAMES,
            caps.watermarkedEntriesMax,
            "watermarked residency must be exactly focus + ±2",
        )
        assertEquals(
            PreviewWorkingSetBudget.WORKING_SET_FRAMES + 1,
            caps.sourceEntriesMax,
            "sources need one slot of headroom for the CLAMP draft decode",
        )
    }

    @Test
    fun pane720_keepsHistoricalFloors() {
        val caps = PreviewWorkingSetBudget.caps(PreviewResolutionPolicy.BUCKET_720, eightGib)
        assertEquals(PreviewWorkingSetBudget.SOURCE_BYTES_FLOOR, caps.sourceBytesMax)
        assertEquals(PreviewWorkingSetBudget.WATERMARKED_BYTES_FLOOR, caps.watermarkedBytesMax)
        assertEquals(
            PreviewWorkingSetBudget.SOURCE_BYTES_FLOOR +
                PreviewWorkingSetBudget.WATERMARKED_BYTES_FLOOR,
            caps.jointBytesMax,
        )
    }

    @Test
    fun lowMemory_compressesJointTo64MiB() {
        val caps = PreviewWorkingSetBudget.caps(
            PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX,
            threeGib,
        )
        assertTrue(caps.jointBytesMax <= PreviewWorkingSetBudget.LOW_MEMORY_JOINT_MAX)
        assertEquals(
            caps.sourceBytesMax + caps.watermarkedBytesMax,
            caps.jointBytesMax,
        )
    }

    @Test
    fun large3840_highMemory_capsJointAt128MiB() {
        val caps = PreviewWorkingSetBudget.caps(
            PreviewResolutionPolicy.BUCKET_3840,
            eightGib,
        )
        assertTrue(caps.jointBytesMax <= PreviewWorkingSetBudget.HIGH_MEMORY_JOINT_MAX)
        assertTrue(
            5 * PreviewWorkingSetBudget.bytesPerFrame(3840) > caps.sourceBytesMax,
            "3840 five-frame formula must be compressed by the 128 MiB joint ceiling",
        )
    }

    @Test
    fun phoneMaxLongEdge_stays1920() {
        assertEquals(1920, PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX)
    }
}
