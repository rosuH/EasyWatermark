package me.rosuh.easywatermark.ui.export

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.session.ExportErrorCodes
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState.Busy
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState.Done
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState.Failed
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState.Waiting

/** Export rows while one or several photos run at once. */
class EditorExportItemsTest {

    private val done = JobState.Success(Result.success(MediaRef("/out")))
    private val failed = JobState.Failure(Result.failure<MediaRef>(null, code = ExportErrorCodes.IO, message = "x"))

    private fun rows(vararg jobs: JobState, parallel: Boolean = false) = editorExportItems(
        jobs.mapIndexed { i, job -> ImageInfo(MediaRef("/p/$i.jpg"), 10, 10, jobState = job) },
        running = true,
        finished = false,
        parallel = parallel,
    ).map { it.state }

    @Test
    fun severalBusyPhotos_allTurn_andFailuresBetweenThemShow() {
        assertEquals(
            listOf(Busy, Failed, Done, Busy, Waiting),
            rows(JobState.Ing, failed, done, JobState.Ing, JobState.Ready, parallel = true),
        )
        assertEquals(listOf(Busy, Failed, Busy), rows(JobState.Ing, failed, JobState.Ing))
    }

    @Test
    fun aLaterPhotoThatFailedFirst_showsInAParallelRun() {
        assertEquals(listOf(Busy, Done, Failed), rows(JobState.Ing, done, failed, parallel = true))
    }

    @Test
    fun serialRun_isUnchanged() {
        assertEquals(listOf(Done, Failed, Busy, Waiting, Waiting), rows(done, failed, JobState.Ing, failed, JobState.Ready))
    }
}
