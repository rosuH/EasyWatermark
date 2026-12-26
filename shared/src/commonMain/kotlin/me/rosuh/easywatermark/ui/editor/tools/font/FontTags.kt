package me.rosuh.easywatermark.ui.editor.tools.font

import me.rosuh.easywatermark.data.model.WatermarkFontRef

/**
 * The old font panel's test tags, kept on the equivalent new nodes: the iOS agent script
 * `editor-font-system-select-export@ios.ad` and `docs/testmap/map.yaml` (`editorFontEntryRow`) name
 * them.
 */
internal object FontTags {
    /** The Font panel's trigger row (inside `editorPanel-font-fontRow`). */
    const val EntryRow = "editorFontEntryRow"

    /** Fill / Stroke (around `editorPanel-font-paint`). */
    const val PaintStyle = "editorPaintStyle"

    /** The font list's body. */
    const val Panel = "editorFontPanel"
    const val Search = "editorFontSearch"
    const val SearchClear = "editorFontSearchClear"
    const val SearchNoMatches = "editorFontSearchNoMatches"
    const val SourceTabs = "editorFontSourceTabs"

    /** Short windows: the search and source controls as the list's first item (they scroll with it). */
    const val ScrollingControls = "editorFontScrollingControls"
    const val SystemList = "editorFontSystemList"
    const val ImportedList = "editorFontImportedList"
    const val SystemLoading = "editorFontSystemLoading"
    const val ImportedLoading = "editorFontImportedLoading"
    const val SystemEmpty = "editorFontSystemEmpty"
    const val ImportedEmpty = "editorFontImportedEmpty"
    const val SystemError = "editorFontSystemError"
    const val ImportedError = "editorFontImportedError"

    /** The button under either error: loads both lists again. */
    const val Retry = "editorFontRetry"
    const val Unavailable = "editorFontUnavailable"
    const val LegacyNote = "editorFontLegacyNote"
    const val Import = "editorFontImport"
    const val ImportCancel = "editorFontImportCancel"
    const val Importing = "editorFontImporting"
    const val ImportSummary = "editorFontImportSummary"
    const val ImportFailuresToggle = "editorFontImportFailuresToggle"

    /** "System default" (the list's first row). */
    const val DefaultRow = "editorFontDefault"

    /** A font row: `editorFontEntry-<fingerprint>` (`system:ios:Times New Roman`, `imported:<sha>`). */
    fun entry(ref: WatermarkFontRef): String = if (ref is WatermarkFontRef.Default) DefaultRow else "editorFontEntry-${ref.fingerprint()}"

    /** A source segment: `editorFontSource-system` / `-imported`. */
    /**
     * A font row by its place in the list shown (0 is "System default" in the system list), on a frame
     * around the row: stable whatever the font's name, for scripts that cannot know the device's
     * fonts. The row itself keeps [entry].
     */
    fun row(index: Int): String = "editorFontRow-$index"

    fun source(imported: Boolean): String = "editorFontSource-${if (imported) "imported" else "system"}"
}
