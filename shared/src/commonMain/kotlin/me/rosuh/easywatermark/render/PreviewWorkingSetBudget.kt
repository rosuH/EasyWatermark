package me.rosuh.easywatermark.render

/**
 * Caps for the editor preview working set: the Sources of focus + ±2.
 *
 * **Entry counts decide residency; bytes are only a memory fence.** The fence assumes the largest
 * frame a long edge allows ([bytesPerFrame]: a square), so it holds the working set for every
 * aspect ratio wherever the ceiling leaves room.
 *
 * Nothing writes [PreviewPurpose.Watermarked] since the editor paints live layers (ADR-0033), so
 * Source gets the bytes first and Watermarked only what Source cannot use. The ceilings did not
 * move ([HIGH_MEMORY_JOINT_MAX], [LOW_MEMORY_JOINT_MAX]). What fits under them, as frames resident:
 *
 * | long edge | high, 4:3 | high, 1:1 | low, 4:3 | low, 1:1 |
 * |---|---|---|---|---|
 * | 1920 | 6 | 6 | 6 | 4 |
 * | 2560 | 6 | 5 | 3 | 2 |
 * | 3840 | 3 | 2 | 1 | 1 |
 *
 * Where that is below 5, focus + ±2 does not fit: hosts warm the nearest neighbours only
 * ([PreviewImageRepository.loadIfFits]) and the focus stays pinned
 * ([PreviewImageRepository.setFocusFromOwner]).
 *
 * Historical floors keep a 720 pane from shrinking below the R1 12 / 48 MiB purpose caps. Device
 * memory only **compresses** the joint when the formula would exceed the ceiling — it never
 * invents a third cache layer.
 */
@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
object PreviewWorkingSetBudget {
    const val WORKING_SET_FRAMES: Int = 5
    const val SOURCE_BYTES_FLOOR: Long = 12L * 1024 * 1024
    const val WATERMARKED_BYTES_FLOOR: Long = 48L * 1024 * 1024
    const val LOW_MEMORY_JOINT_MAX: Long = 64L * 1024 * 1024
    const val HIGH_MEMORY_JOINT_MAX: Long = 128L * 1024 * 1024

    /** 3.5 GiB. Below this, joint is held at [LOW_MEMORY_JOINT_MAX]. */
    const val LOW_MEMORY_THRESHOLD_BYTES: Long = 3_758_096_384L

    /**
     * Worst-case ARGB bytes for one decoded frame whose long edge is [longEdgePx].
     *
     * Square, not 4:3. For a fixed long edge the area is `longEdge × shortEdge`, so it peaks when
     * the short edge equals the long edge — 1:1 is the most expensive shape a frame can be, and
     * every other aspect ratio (4:3, 5:4, and panoramas most of all) costs strictly less. A fence
     * has to assume the largest frame it can be asked to hold, which is why it sits at 1:1.
     *
     * This is **larger** than the old 4:3 model by 4/3, so it raises every byte cap. That is
     * deliberate — the old model under-counted real frames and silently evicted them — and it is
     * bounded: see [caps] for the ceiling that clamps the result.
     */
    fun bytesPerFrame(longEdgePx: Int): Long {
        val edge = longEdgePx.coerceAtLeast(1).toLong()
        return edge * edge * 4L
    }

    /**
     * ARGB bytes of a [widthPx] × [heightPx] photo decoded to at most [longEdgePx], for
     * [PreviewImageRepository.loadIfFits]; the worst case ([bytesPerFrame]) while the size is not
     * known (a side of 1 or less).
     */
    fun estimatedFrameBytes(widthPx: Int, heightPx: Int, longEdgePx: Int): Long {
        if (widthPx <= 1 || heightPx <= 1) return bytesPerFrame(longEdgePx)
        val longSide = maxOf(widthPx, heightPx).toLong()
        val shortSide = minOf(widthPx, heightPx).toLong()
        val edge = minOf(longSide, longEdgePx.coerceAtLeast(1).toLong())
        // Rounded up: decoders differ by a pixel on the short side.
        val scaledShort = (shortSide * edge + longSide - 1) / longSide
        return edge * scaledShort * 4L
    }

    /**
     * Per-purpose and joint byte fences for [longEdgePx], clamped by device memory.
     *
     * Worst-case resident bytes at the phone 1920 cap: six square Sources are 84.4 MiB, inside the
     * 128 MiB high-memory joint; on a device below [LOW_MEMORY_THRESHOLD_BYTES] Source may fill the
     * whole 64 MiB joint (four square frames, 56.3 MiB). Before, half of each joint was held for
     * Watermarked frames that nobody wrote, so real residency can now be up to twice the old
     * 64 / 32 MiB Source fence, still inside the approved ceilings.
     */
    fun caps(longEdgePx: Int, physicalMemoryBytes: Long): PreviewWorkingSetCaps {
        val jointCeiling = if (physicalMemoryBytes < LOW_MEMORY_THRESHOLD_BYTES) {
            LOW_MEMORY_JOINT_MAX
        } else {
            HIGH_MEMORY_JOINT_MAX
        }
        val sourceBytesMax = (SOURCE_ENTRIES_MAX * bytesPerFrame(longEdgePx))
            .coerceIn(SOURCE_BYTES_FLOOR, jointCeiling)
        val jointBytesMax = (sourceBytesMax + WATERMARKED_BYTES_FLOOR).coerceAtMost(jointCeiling)
        return PreviewWorkingSetCaps(
            longEdgePx = longEdgePx.coerceAtLeast(1),
            sourceBytesMax = sourceBytesMax,
            watermarkedBytesMax = jointBytesMax - sourceBytesMax,
            jointBytesMax = jointBytesMax,
            sourceEntriesMax = SOURCE_ENTRIES_MAX,
            watermarkedEntriesMax = WORKING_SET_FRAMES,
        )
    }

    /**
     * One more Source than the working set: a CLAMP drag decodes its draft at a shorter long edge,
     * so mid-gesture a sixth Source entry legitimately exists. Without the headroom the drag would
     * evict a neighbour's decode — the single most expensive thing to rebuild.
     */
    private const val SOURCE_ENTRIES_MAX: Int = WORKING_SET_FRAMES + 1
}

@OptIn(kotlin.experimental.ExperimentalObjCRefinement::class)
@kotlin.native.HiddenFromObjC
data class PreviewWorkingSetCaps(
    val longEdgePx: Int,
    val sourceBytesMax: Long,
    val watermarkedBytesMax: Long,
    val jointBytesMax: Long,
    val sourceEntriesMax: Int,
    val watermarkedEntriesMax: Int,
)
