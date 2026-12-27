package me.rosuh.easywatermark.session

import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class IosExportParallelismTest {

    private val gib = 1024L * 1024 * 1024
    private val twelveMp = 12_192_768L
    private val fortyEightMp = 48_771_072L

    private fun atOnce(pixels: List<Long>, available: Long, cores: Int = 6) =
        IosExportParallelism.photosAtOnce(pixels, available, cores)

    @Test
    fun cores_decide_while_memory_is_plenty() {
        assertEquals(3, atOnce(List(10) { twelveMp }, 2 * gib))
        assertEquals(4, atOnce(List(10) { twelveMp }, 8 * gib, cores = 10))
        assertEquals(1, atOnce(List(10) { twelveMp }, 8 * gib, cores = 2))
    }

    @Test
    fun very_large_photos_go_one_by_one_when_memory_is_short() {
        assertEquals(1, atOnce(List(10) { fortyEightMp }, 2 * gib))
        assertEquals(2, atOnce(List(10) { fortyEightMp }, 5 * gib / 2))
        assertEquals(1, atOnce(List(10) { twelveMp }, gib / 2))
    }

    /** One frame, a cell at its size limit and a scaled sticker as large: 4 + 16 + 16 MiB at 1 MP. */
    @Test
    fun small_photos_leave_room_for_the_largest_cell_and_sticker() {
        val mib = 1024L * 1024
        for (available in 100L..600L step 20) {
            val count = atOnce(List(10) { mib }, available * mib, cores = 10)
            assertTrue(count == 1 || count * 36 * mib <= available * mib / 2, "$count at once in $available MiB")
        }
    }

    /** Any photos of the batch can end up next to each other, the two largest too. */
    @Test
    fun the_largest_photos_count_wherever_they_are_in_the_batch() {
        val mostlySmall = List(8) { twelveMp } + fortyEightMp + fortyEightMp
        assertEquals(1, atOnce(mostlySmall, 2 * gib))
        assertEquals(atOnce(mostlySmall, 2 * gib), atOnce(mostlySmall.reversed(), 2 * gib))
    }

    @Test
    fun at_least_one_photo_always_runs() {
        assertEquals(1, atOnce(listOf(fortyEightMp), 0))
        assertEquals(1, atOnce(emptyList(), 0))
        assertEquals(1, IosExportParallelism.forPhotos(listOf("/no/such/photo")))
    }

    /** The export list asks the port instead of reading every photo header a second time. */
    @Test
    fun the_port_remembers_whether_the_run_is_parallel() {
        val port = IosExportPipelinePort()
        assertFalse(port.isParallel)
        val many = List(8) { ImageInfo(MediaRef("/no/such/photo$it")) }
        assertEquals(port.maxParallelExports(many) > 1, port.isParallel)
        assertEquals(1, port.maxParallelExports(many.take(1)))
        assertFalse(port.isParallel)
    }

    @Test
    fun this_process_has_memory_left() {
        assertTrue(IosExportParallelism.availableBytes() > 0)
    }
}
