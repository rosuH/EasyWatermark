package me.rosuh.easywatermark.ui

import me.rosuh.easywatermark.ui.theme.EwmBreakpoint

/**
 * Hand-rolled editor layout class (ADR-0026 / S1; UI refresh phase 5: the height counts, design
 * system guide 04 "窗口尺寸"). Hosts feed the window size in Dp (never platform types); the class
 * is pure geometry, the shell a class gets is [me.rosuh.easywatermark.ui.editor.EditorLayoutSpec].
 *
 * | Class | Window | Editor today |
 * |---|---|---|
 * | [Compact] | width < 600 (`bp-medium`) | phone dock |
 * | [CompactShort] | width < 600, height < 560 (`bp-short`) | phone dock, filmstrip as the top bar counter, floating panel (ADR-0026-A3) |
 * | [Medium] | 600–799, height ≤ 1.3 × width (`bp-tall-ratio`) | phone dock (ADR-0026-A1 is not signed: see [EDITOR_A1_MEDIUM_USES_INSPECTOR]) |
 * | [MediumTall] | 600–799, height > 1.3 × width | phone dock, panel at most `dock-max` 560 wide |
 * | [Short] | width ≥ 600, height < 560, at any width | start-edge rail + tabbed inspector (ADR-0026-A2) |
 * | [Expanded] | 800–1439 (`bp-expanded`) | toolbar, stage + filmstrip, five-group inspector |
 * | [Wide] | ≥ 1440 (`bp-wide`) | as Expanded; groups do not fold |
 *
 * A height that is not known (≤ 0 or not finite) counts as tall: [Short] and [CompactShort] need a
 * real height under 560, and the tall ratio a real height too.
 */
enum class EditorLayoutClass {
    Compact,
    CompactShort,
    Medium,
    MediumTall,
    Short,
    Expanded,
    Wide,
    ;

    /** Whether this class lays the editor out with the inspector (five groups, or tabbed in [Short]). */
    val usesInspector: Boolean
        get() = when (this) {
            Short, Expanded, Wide -> true
            Medium -> EDITOR_A1_MEDIUM_USES_INSPECTOR
            Compact, CompactShort, MediumTall -> false
        }
}

/**
 * ADR-0026-A1 ("a 600–799 window no taller than 1.3 × its width uses the inspector") is not signed:
 * the lead ruled the conservative side, so [EditorLayoutClass.Medium] keeps the phone dock like
 * [EditorLayoutClass.MediumTall]. Signing A1 is this one constant (tests pin both values' tables).
 */
const val EDITOR_A1_MEDIUM_USES_INSPECTOR: Boolean = false

/** Width at which [EditorLayoutClass.Medium] begins (inclusive), in Dp. */
const val EDITOR_LAYOUT_MEDIUM_MIN_WIDTH_DP: Float = 600f

/**
 * Width at which supporting-pane A ([EditorLayoutClass.Expanded]) begins (inclusive), in Dp.
 * ADR-0026 D1, amended 2026-08-16: 840 → 800.
 *
 * Material's Expanded boundary is 840, but every 11" iPad lands just under it in portrait
 * (Air 11" 820pt, Pro 11" 834pt) and fell back to the phone stack. The inspector is a fixed
 * [EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP] rail, so the preview pane still gets ~416dp at 800 —
 * wider than any phone the Compact path already serves. 800 rather than 820 keeps headroom
 * against safe-area inset consumption; nothing in the iPad lineup sits between 744 and 820,
 * so the two values are equivalent in practice.
 */
const val EDITOR_LAYOUT_EXPANDED_MIN_WIDTH_DP: Float = 800f

/**
 * Width band for [EditorLayoutClass.Wide] (inclusive), in Dp.
 * Historically ADR-0026 C-W1 three-zone; chrome is dual-pane same as Expanded (owner 2026-08-10).
 */
const val EDITOR_LAYOUT_WIDE_MIN_WIDTH_DP: Float = 1440f

/**
 * Classify a host window from its size in **Dp** (logical pixels, not raw px), by the breakpoint
 * tokens. Non-finite or non-positive widths map to [EditorLayoutClass.Compact]; an unknown height
 * (≤ 0 or not finite, the default) counts as tall.
 */
fun editorLayoutClass(widthDp: Float, heightDp: Float = 0f): EditorLayoutClass {
    if (!widthDp.isFinite() || widthDp <= 0f) return EditorLayoutClass.Compact
    val breakpoint = EwmBreakpoint.Default
    val heightKnown = heightDp.isFinite() && heightDp > 0f
    val short = heightKnown && heightDp < breakpoint.bpShort.value
    return when {
        widthDp < breakpoint.bpMedium.value -> if (short) EditorLayoutClass.CompactShort else EditorLayoutClass.Compact
        short -> EditorLayoutClass.Short
        widthDp >= breakpoint.bpWide.value -> EditorLayoutClass.Wide
        widthDp >= breakpoint.bpExpanded.value -> EditorLayoutClass.Expanded
        heightKnown && heightDp > breakpoint.bpTallRatio * widthDp -> EditorLayoutClass.MediumTall
        else -> EditorLayoutClass.Medium
    }
}

/**
 * Gallery adaptive min cell size (Dp). At ~360dp width with ~1.5dp gutters yields ~4 columns;
 * wider windows gain more columns (not fixed-4-only).
 */
const val GALLERY_ADAPTIVE_MIN_CELL_DP: Float = 80f

/** Supporting-pane inspector max width (Dp). Fixed rail — A polish P1. */
const val EDITOR_EXPANDED_CONTROLS_PANE_MAX_DP: Float = 360f

/** Horizontal padding inside supporting panes (Dp) — A polish letterbox/clip fix. */
const val EDITOR_SUPPORTING_PANE_PADDING_DP: Float = 12f
