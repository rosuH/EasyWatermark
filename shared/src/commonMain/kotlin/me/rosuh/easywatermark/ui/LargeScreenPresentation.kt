package me.rosuh.easywatermark.ui

/**
 * Shared presentation helper for windows that use the inspector. Breakpoints stay in
 * [editorLayoutClass] — do not re-open ADR-0026 here.
 */

/**
 * "This window uses the inspector" (UI refresh phase 5; ADR-0026 amendment consequences): the
 * five-group inspector (Expanded, Wide) or the short window's tabbed one (Short, ADR-0026-A2), and
 * Medium once ADR-0026-A1 is signed. Callers that still present something themselves (About)
 * route large-surface checks through it, never a raw width
 * compare: true = the large-window presentation (centred dialog, page measure), false = the phone's
 * (bottom sheet).
 */
fun usesLargeScreenDialog(layoutClass: EditorLayoutClass): Boolean = layoutClass.usesInspector
