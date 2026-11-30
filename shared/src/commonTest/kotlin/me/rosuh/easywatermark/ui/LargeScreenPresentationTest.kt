package me.rosuh.easywatermark.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** `usesLargeScreenDialog` = "this window uses the inspector" (UI refresh phase 5, ADR-0026 amendment). */
class LargeScreenPresentationTest {

    @Test
    fun dual_pane_uses_large_dialog() {
        assertTrue(usesLargeScreenDialog(EditorLayoutClass.Expanded))
        assertTrue(usesLargeScreenDialog(EditorLayoutClass.Wide))
        assertFalse(usesLargeScreenDialog(EditorLayoutClass.Compact))
        assertFalse(usesLargeScreenDialog(EditorLayoutClass.Medium))
    }

    /** Short windows from 600 wide use the tabbed inspector (ADR-0026-A2); the phone-stack classes do not. */
    @Test
    fun inspector_windows_include_short_and_exclude_the_dock_classes() {
        assertTrue(usesLargeScreenDialog(EditorLayoutClass.Short))
        assertFalse(usesLargeScreenDialog(EditorLayoutClass.CompactShort))
        assertFalse(usesLargeScreenDialog(EditorLayoutClass.MediumTall))
        // ADR-0026-A1 unsigned: Medium keeps the dock until the constant flips.
        assertEquals(EDITOR_A1_MEDIUM_USES_INSPECTOR, usesLargeScreenDialog(EditorLayoutClass.Medium))
        EditorLayoutClass.entries.forEach { assertEquals(it.usesInspector, usesLargeScreenDialog(it), "$it") }
    }

    @Test
    fun form_inspector_matches_dual_pane() {
        assertTrue(usesFormInspectorPath(EditorLayoutClass.Expanded))
        assertFalse(usesFormInspectorPath(EditorLayoutClass.Compact))
    }
}
