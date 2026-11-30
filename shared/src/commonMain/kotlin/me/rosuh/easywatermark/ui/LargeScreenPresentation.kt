package me.rosuh.easywatermark.ui

/**
 * Shared presentation helpers for windows that use the inspector (export / template / about measure).
 * Breakpoints stay in [editorLayoutClass] — do not re-open ADR-0026 here.
 */

/**
 * "This window uses the inspector" (UI refresh phase 5; ADR-0026 amendment consequences): the
 * five-group inspector (Expanded, Wide) or the short window's tabbed one (Short, ADR-0026-A2), and
 * Medium once ADR-0026-A1 is signed. Callers that still present something themselves (export,
 * About, the legacy editor's sheets) route large-surface checks through it, never a raw width
 * compare: true = the large-window presentation (centred dialog, page measure), false = the phone's
 * (bottom sheet).
 */
fun usesLargeScreenDialog(layoutClass: EditorLayoutClass): Boolean = layoutClass.usesInspector

/** True when the legacy editor's dual-pane form inspector path is active (same windows as [usesLargeScreenDialog]). */
fun usesFormInspectorPath(layoutClass: EditorLayoutClass): Boolean =
    usesLargeScreenDialog(layoutClass)

/** About / OSS readable content max width (Dp). */
const val ABOUT_CONTENT_MAX_WIDTH_DP: Float = 840f

/** Centered export dialog preferred width (Dp). */
const val EXPORT_DIALOG_MAX_WIDTH_DP: Float = 720f

/** Template list dialog preferred width (Dp). */
const val TEMPLATE_DIALOG_MAX_WIDTH_DP: Float = 560f

/** Long-form body measure (~65ch at 14sp body). */
const val LONG_TEXT_MAX_WIDTH_DP: Float = 520f
