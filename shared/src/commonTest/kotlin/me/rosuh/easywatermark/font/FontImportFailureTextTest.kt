package me.rosuh.easywatermark.font

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class FontImportFailureTextTest {

    @Test
    fun source_failure_shows_the_localized_source_and_reason() {
        val failure = FontImportFailureText.sourceFailure()
        assertEquals(FontImportFailureText.GENERIC_SOURCE, failure.fileName)
        assertEquals(FontImportFailureReason.Unreadable, failure.reason)
        val line = FontImportFailureText.visibleLine(
            failure.fileName,
            localizedReason = "The file could not be read",
            localizedSource = "Import",
        )
        assertEquals("Import: The file could not be read", line)
    }

    @Test
    fun raw_tree_uri_filename_is_replaced() {
        val uri = "content://com.android.providers.downloads.documents/tree/raw:"
        val line = FontImportFailureText.visibleLine(uri, "open failed", "Import")
        assertFalse("content://" in line.lowercase(), line)
        assertEquals("Import: open failed", line)
    }

    @Test
    fun an_ordinary_file_name_is_kept() {
        assertEquals("Bad.ttf: The file is empty", FontImportFailureText.visibleLine("Bad.ttf", "The file is empty", "Import"))
    }
}
