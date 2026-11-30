package me.rosuh.easywatermark.ui.editor

import me.rosuh.easywatermark.ui.EditorLayoutClass

/**
 * Debug switch for the UI refresh (remove in phase 7): forces the OLD phone editor (three tabs and
 * option carousel) on windows that would get the new phone shell, so the two can be compared on a
 * device and the old-path tests, testmap and agent scripts keep running until the tools exist.
 * Off by default (the new shell). Hosts set it once at start-up, before the editor composes:
 *
 * - Android (debug builds): launch extra `--ez ewm_legacy_editor true|false`, remembered in the
 *   app's debug preferences until changed.
 * - Desktop: `-Dewm.legacyEditor=true` or `EWM_LEGACY_EDITOR=1`.
 * - iOS: the user default `EWMLegacyEditor` (launch argument `-EWMLegacyEditor YES`, or
 *   `defaults write` on the simulator).
 *
 * Store capture no longer needs it: `EditorScreen` maps the old tab / option / sheet hooks onto the
 * new dock (`storeCaptureTool`).
 *
 * Inspector windows (≥ 800 dp) always use the old dual-pane code until phase 5.
 */
object EditorShellSwitch {
    var forceLegacyPhoneEditor: Boolean = false
}

/** Whether `EditorScreen` draws the new phone shell: windows in the phone stack (Compact, Medium) unless [legacy]. */
internal fun usesPhoneEditorShell(layoutClass: EditorLayoutClass, legacy: Boolean): Boolean =
    !legacy && (layoutClass == EditorLayoutClass.Compact || layoutClass == EditorLayoutClass.Medium)
