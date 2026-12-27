package me.rosuh.easywatermark.desktop

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result

/** "View in folder" follows the outputs of the run it reports, never an earlier run's. */
class LastExportedFileTest {

    private val old = Result.success(MediaRef("/old/a-ewm.jpg"))
    private val new = Result.success(MediaRef("/new/b-ewm.jpg"))
    private val failed = Result.failure<MediaRef>(code = "x")

    private fun photo(name: String, result: Result<*>?, job: JobState) =
        ImageInfo(MediaRef("/p/$name.jpg"), result = result, jobState = job)

    @Test
    fun aRunThatWroteNothing_hasNoFile() {
        assertNull(lastExportedFile(emptyList()))
        assertNull(lastExportedFile(listOf(photo("a", failed, JobState.Failure(failed)))))
        // Cancelled before this photo: it still carries the file of the run before.
        assertNull(lastExportedFile(listOf(photo("a", old, JobState.Ready))))
    }

    @Test
    fun theLastWrittenFileOfTheRun() {
        val run = listOf(
            photo("a", new, JobState.Success(new)),
            photo("b", failed, JobState.Failure(failed)),
            photo("c", old, JobState.Ready),
        )
        assertEquals(File("/new/b-ewm.jpg"), lastExportedFile(run))
    }
}
