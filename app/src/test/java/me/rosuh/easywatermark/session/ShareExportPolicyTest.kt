package me.rosuh.easywatermark.session

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/** ADR-0048: share-without-saving run rules and the share cache's naming and pruning (plain JVM). */
class ShareExportPolicyTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun finished(ok: Int, failed: Int, total: Int, processed: Int = ok + failed) = ExportJobState(
        isSaving = false,
        isFinished = true,
        completedCount = ok,
        totalCount = total,
        successCount = ok,
        failureCount = failed,
        processedCount = processed,
    )

    @Test
    fun reset_onlyWhenTheTargetChanges() {
        assertFalse(ShareExportPolicy.needsReset(null, ExportTarget.ShareCache))
        assertFalse(ShareExportPolicy.needsReset(null, ExportTarget.Gallery))
        assertFalse("retry of a share run keeps its renders", ShareExportPolicy.needsReset(ExportTarget.ShareCache, ExportTarget.ShareCache))
        assertFalse(ShareExportPolicy.needsReset(ExportTarget.Gallery, ExportTarget.Gallery))
        assertTrue("save to gallery after a share run re-exports", ShareExportPolicy.needsReset(ExportTarget.ShareCache, ExportTarget.Gallery))
        assertTrue(ShareExportPolicy.needsReset(ExportTarget.Gallery, ExportTarget.ShareCache))
    }

    @Test
    fun shareSheet_opensOnlyWhenEveryPhotoRendered() {
        assertTrue(ShareExportPolicy.opensShareSheet(finished(ok = 1, failed = 0, total = 1)))
        assertTrue(ShareExportPolicy.opensShareSheet(finished(ok = 3, failed = 0, total = 3)))
        assertFalse("part result", ShareExportPolicy.opensShareSheet(finished(ok = 2, failed = 1, total = 3)))
        assertFalse("all failed", ShareExportPolicy.opensShareSheet(finished(ok = 0, failed = 3, total = 3)))
        assertFalse("cancelled", ShareExportPolicy.opensShareSheet(finished(ok = 1, failed = 0, total = 3, processed = 1)))
        assertFalse("empty", ShareExportPolicy.opensShareSheet(finished(ok = 0, failed = 0, total = 0)))
        assertFalse("running", ShareExportPolicy.opensShareSheet(finished(1, 0, 1).copy(isSaving = true, isFinished = false)))
        assertFalse("idle", ShareExportPolicy.opensShareSheet(ExportJobState()))
    }

    @Test
    fun newFile_usesGalleryNamePatternAndNeverCollides() {
        val store = ShareCacheStore(File(tmp.root, ShareCacheStore.DIR_NAME), clock = { 1_700_000_000_000L })
        val a = store.newFile("jpg")
        val b = store.newFile("jpg")
        val c = store.newFile("png")
        assertEquals("ewm_1700000000000.jpg", a.name)
        assertEquals("ewm_1700000000000_2.jpg", b.name)
        assertEquals("ewm_1700000000000.png", c.name)
        assertTrue(a.exists() && b.exists() && c.exists())
        assertEquals(File(tmp.root, "share"), a.parentFile)
    }

    @Test
    fun prune_dropsOldFilesOnly_andKeepsTheBatchOutputs() {
        var now = 1_700_000_000_000L
        val dir = File(tmp.root, "share")
        val store = ShareCacheStore(dir, maxAgeMillis = 60_000L, clock = { now })
        val old = store.newFile("jpg").apply { setLastModified(now - 120_000L) }
        now += 1
        val kept = store.newFile("jpg").apply { setLastModified(now - 120_000L) }
        now += 1
        val fresh = store.newFile("jpg").apply { setLastModified(now - 1_000L) }
        assertEquals(1, store.prune(keep = setOf(kept.name)))
        assertFalse(old.exists())
        assertTrue(kept.exists())
        assertTrue(fresh.exists())
    }

    @Test
    fun prune_withoutFolder_isANoOp() {
        val store = ShareCacheStore(File(tmp.root, "missing"))
        assertEquals(0, store.prune())
    }
}
