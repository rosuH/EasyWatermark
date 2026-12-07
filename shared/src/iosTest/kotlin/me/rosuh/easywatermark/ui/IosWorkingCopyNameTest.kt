package me.rosuh.easywatermark.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.session.IosSourceStager
import me.rosuh.easywatermark.ui.editor.EditorWorkingCopyNamePrefixes
import me.rosuh.easywatermark.ui.editor.editorFileNameParts

/**
 * The editor's export rows and toolbar hide the names of the working copies the iOS import writes
 * (the import keeps no original name, so a row reads "Photo N of M"). The prefix the editor knows
 * must match what [IosSourceStager] really writes, or `ewm_src_<UUID>` would show again.
 */
class IosWorkingCopyNameTest {
    @Test
    fun stagedSourceHasNoNameToShow() {
        val path = IosSourceStager.stageBytes(byteArrayOf(1, 2, 3, 4))
        try {
            assertEquals(null to null, editorFileNameParts(MediaRef(path)), "staged $path")
        } finally {
            IosSourceStager.deleteQuietly(path)
        }
    }

    @Test
    fun provisionalPrefixIsKnown() {
        assertEquals(true, IosSourceStager.PROVISIONAL_PREFIX in EditorWorkingCopyNamePrefixes)
    }
}
