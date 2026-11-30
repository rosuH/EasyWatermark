package me.rosuh.easywatermark.ui.editor

import me.rosuh.easywatermark.ui.EditorLayoutClass

/**
 * Debug switch for the UI refresh (remove in phase 7): forces the OLD editor (the three-tab phone
 * editor with its option carousel, and the old dual-pane inspector) on every window, so the old and
 * new editors can be compared on a device and the old-path tests, testmap and agent scripts keep
 * running until the new tools exist. Off by default (the new shells). Hosts set it once at
 * start-up, before the editor composes:
 *
 * - Android (debug builds): launch extra `--ez ewm_legacy_editor true|false`, remembered in the
 *   app's debug preferences until changed.
 * - Desktop: `-Dewm.legacyEditor=true` or `EWM_LEGACY_EDITOR=1`.
 * - iOS: the user default `EWMLegacyEditor` (launch argument `-EWMLegacyEditor YES`, or
 *   `defaults write` on the simulator).
 *
 * Store capture no longer needs it: `EditorScreen` maps the old tab / option / sheet hooks onto the
 * new dock and inspector (`storeCaptureTool`).
 */
object EditorShellSwitch {
    var forceLegacyEditor: Boolean = false
}

/**
 * The shell `EditorScreen` draws for [layoutClass]: null = the legacy editor ([legacy], the debug
 * switch), else the new dock or inspector shell as [EditorLayoutSpec] decides.
 */
internal fun editorShellFor(layoutClass: EditorLayoutClass, legacy: Boolean): EditorShellKind? =
    if (legacy) null else EditorLayoutSpec.of(layoutClass, widthDp = 0f).shell

/** Whether `EditorScreen` draws the new phone shell: windows in the phone stack unless [legacy]. */
internal fun usesPhoneEditorShell(layoutClass: EditorLayoutClass, legacy: Boolean): Boolean =
    editorShellFor(layoutClass, legacy) == EditorShellKind.Dock
