@file:OptIn(ExperimentalForeignApi::class)

package me.rosuh.easywatermark.session

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.sizeOf
import kotlinx.cinterop.value
import me.rosuh.easywatermark.render.IosImageIODecoder
import me.rosuh.easywatermark.render.WatermarkCellComposer
import platform.Foundation.NSProcessInfo
import platform.darwin.KERN_SUCCESS
import platform.darwin.TASK_VM_INFO
import platform.darwin.integer_tVar
import platform.darwin.mach_msg_type_number_tVar
import platform.darwin.mach_task_self_
import platform.darwin.task_info
import platform.darwin.task_vm_info_data_t

/**
 * How many photos one export run may hold at full size at the same time (ADR-0051).
 *
 * The limit is memory first: iOS ends an app that passes its limit, without an error to catch. Then
 * the cores: decode, draw and JPEG encode keep one busy per photo, and half of them (3 on an iPhone)
 * leaves the fast ones some room for the UI. Above [MAX_PARALLEL] storage and memory traffic decide.
 */
internal object IosExportParallelism {

    fun forPhotos(paths: List<String>): Int = photosAtOnce(
        pixelCounts = paths.map { path ->
            // Header only. An unreadable photo fails in its own export.
            runCatching { IosImageIODecoder.metadata(path) }.getOrNull()
                ?.let { it.width.toLong() * it.height } ?: UNKNOWN_PIXELS
        },
        availableBytes = availableBytes(),
        cores = NSProcessInfo.processInfo.activeProcessorCount.toInt(),
    )

    /** The largest count for which even the largest photos together stay inside half of [availableBytes]. */
    fun photosAtOnce(pixelCounts: List<Long>, availableBytes: Long, cores: Int): Int {
        val byCores = (cores / 2).coerceIn(1, MAX_PARALLEL)
        var budget = availableBytes / 2
        var count = 0
        for (pixels in pixelCounts.sortedDescending().take(byCores)) {
            budget -= pixels * BYTES_PER_PIXEL + FIXED_BYTES
            if (budget < 0) break
            count += 1
        }
        return count.coerceAtLeast(1)
    }

    /**
     * What `os_proc_available_memory()` returns; Kotlin/Native has no binding for that function. The
     * simulator has no limit and reports 0: a quarter of the memory of the device then.
     */
    fun availableBytes(): Long = memScoped {
        val info = alloc<task_vm_info_data_t>()
        val count = alloc<mach_msg_type_number_tVar>()
        count.value = (sizeOf<task_vm_info_data_t>() / sizeOf<integer_tVar>()).convert()
        val status = task_info(mach_task_self_, TASK_VM_INFO.convert(), info.ptr.reinterpret(), count.ptr)
        val remaining = if (status == KERN_SUCCESS) info.limit_bytes_remaining.toLong() else 0L
        if (remaining > 0L) remaining else NSProcessInfo.processInfo.physicalMemory.toLong() / 4
    }

    /**
     * Three frames: ours, plus the one ImageIO decodes a HEIC into and its buffers, or an EXIF turn.
     * Those two are gone when the file is encoded, and it takes their place.
     */
    private const val BYTES_PER_PIXEL = 3L * 4L

    /**
     * The watermark cell and, while an image cell is drawn, the scaled sticker: 16 MiB each at most
     * ([WatermarkCellComposer.MAX_CELL_RASTER_EDGE_PX]). For photos below 2 MP that is more than the
     * two spare frames.
     */
    private const val FIXED_BYTES = 2L * 16 * 1024 * 1024

    /** 48 MP, the largest photo an iPhone takes. */
    private const val UNKNOWN_PIXELS = 48_000_000L

    private const val MAX_PARALLEL = 4
}
