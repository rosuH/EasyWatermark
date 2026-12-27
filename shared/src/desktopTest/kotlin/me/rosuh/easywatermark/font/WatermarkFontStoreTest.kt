package me.rosuh.easywatermark.font

import okio.FileSystem
import okio.Path.Companion.toOkioPath
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WatermarkFontStoreTest {

    @Test
    fun publish_dedupes_same_bytes_and_keeps_distinct_content() {
        val dir = File("build/tmp-font-store-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(FileSystem.SYSTEM, dir.toOkioPath())
            val a = byteArrayOf(0, 1, 2, 3, 4)
            val b = byteArrayOf(9, 8, 7, 6, 5)
            val first = store.publishBytes("Alpha.ttf", a, accept)
            val dup = store.publishBytes("AlphaCopy.ttf", a, accept)
            val second = store.publishBytes("Beta.otf", b, accept)
            assertIs<FontPublishOutcome.Added>(first)
            assertIs<FontPublishOutcome.Duplicate>(dup)
            assertIs<FontPublishOutcome.Added>(second)
            assertEquals(2, store.listImported().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun recover_orhans_deletes_temp_dirs_only() {
        val dir = File("build/tmp-font-store-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(FileSystem.SYSTEM, dir.toOkioPath())
            File(dir, ".import-abc123").mkdirs()
            File(dir, "not-a-hash").mkdirs()
            store.recoverOrphans()
            assertTrue(!File(dir, ".import-abc123").exists())
            assertTrue(File(dir, "not-a-hash").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun importer_reports_unsupported_and_partial_success() {
        val dir = File("build/tmp-font-import-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(FileSystem.SYSTEM, dir.toOkioPath())
            val result = WatermarkFontImporter.importCandidates(
                store = store,
                candidates = listOf(
                    FontImportCandidate("skip.txt", 4) { okio.Buffer().write(byteArrayOf(1, 2, 3, 4)) },
                    FontImportCandidate("ok.ttf", 3) { okio.Buffer().write(byteArrayOf(1, 2, 3)) },
                ),
                validate = { _, _ -> ValidatedImportedFont("Ok", FontStyleCapability.NormalOnly) },
            )
            assertEquals(1, result.added)
            assertEquals(1, result.failed.size)
            assertEquals(FontImportFailure("skip.txt", FontImportFailureReason.UnsupportedType), result.failed.first())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun damaged_published_directory_is_not_deleted_on_reimport() {
        val dir = File("build/tmp-font-damaged-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(FileSystem.SYSTEM, dir.toOkioPath())
            val bytes = byteArrayOf(1, 2, 3, 4, 5)
            val added = store.publishBytes("Keep.ttf", bytes, accept)
            assertIs<FontPublishOutcome.Added>(added)
            val sha = (added.entry.ref as me.rosuh.easywatermark.data.model.WatermarkFontRef.Imported).sha256
            val published = File(dir, sha)
            File(published, "metadata.json").delete()
            val listed = store.listImported()
            assertEquals(1, listed.size)
            assertFalse(listed.first().available)

            val again = store.publishBytes("Keep.ttf", bytes, accept)
            assertIs<FontPublishOutcome.Failed>(again)
            assertTrue(published.exists())
            assertTrue(File(published, "font.ttf").isFile)
            assertEquals(1, store.listImported().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun at_capacity_identical_bytes_are_duplicate_not_rejected() {
        val dir = File("build/tmp-font-cap-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(
                FileSystem.SYSTEM,
                dir.toOkioPath(),
                FontImportLimits(maxStored = 1),
            )
            val same = byteArrayOf(1, 2, 3, 4, 5)
            val other = byteArrayOf(9, 8, 7, 6, 5)
            assertIs<FontPublishOutcome.Added>(store.publishBytes("Keep.ttf", same, accept))
            val dup = store.publishBytes("KeepCopy.ttf", same, accept)
            assertIs<FontPublishOutcome.Duplicate>(dup)
            assertEquals(1, store.listImported().size)
            val rejected = store.publishBytes("Other.ttf", other, accept)
            assertIs<FontPublishOutcome.Failed>(rejected)
            assertEquals(FontImportFailureReason.StoreFull, rejected.reason)
            assertEquals(1, store.listImported().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun a_file_that_is_no_font_is_told_from_one_that_could_not_be_read() {
        val dir = File("build/tmp-font-reason-${System.nanoTime()}").apply { mkdirs() }
        try {
            val store = WatermarkFontStore(FileSystem.SYSTEM, dir.toOkioPath())
            val noFont = store.publishBytes("Fake.ttf", byteArrayOf(1, 2, 3)) { _, _ -> error("no face") }
            assertIs<FontPublishOutcome.Failed>(noFont)
            assertEquals(FontImportFailureReason.UnsupportedType, noFont.reason)
            val unread = store.publishBytes("Real.ttf", byteArrayOf(1, 2, 3)) { _, _ -> throw okio.IOException("disk") }
            assertIs<FontPublishOutcome.Failed>(unread)
            assertEquals(FontImportFailureReason.Unreadable, unread.reason)
            assertEquals(0, store.listImported().size)
        } finally {
            dir.deleteRecursively()
        }
    }

    private val accept: (ByteArray, String) -> ValidatedImportedFont = { _, _ ->
        ValidatedImportedFont("Test", FontStyleCapability.NormalOnly)
    }
}
