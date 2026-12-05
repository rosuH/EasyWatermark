package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.Immutable
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.theme.EwmBreakpoint

/** Which editor shell a window gets. */
enum class EditorShellKind {
    /** The phone stack: top bar, stage, filmstrip, the tool dock (`EditorPhoneScreen`). */
    Dock,

    /** Toolbar, stage + filmstrip on the start side, the five-group inspector on the end side (`EditorInspectorScreen`). */
    Inspector,

    /** Short windows from 600 wide: start-edge rail, full-height stage, tabbed inspector (`EditorInspectorScreen`, ADR-0026-A2). */
    Rail,
}

/** Where the filmstrip is. */
enum class EditorFilmstripPlacement {
    /** A horizontal strip under the stage (`filmstrip-touch` 64 / `filmstrip-pointer` 76). */
    UnderStage,

    /** A vertical strip in the start-edge rail (short windows from 600 wide). */
    VerticalRail,

    /** Folded into the top bar as `‹ n / m ›` (compact short windows, ADR-0026-A3). */
    TopBarCounter,
}

/** How the phone dock's panel stands. */
enum class EditorDockPlacement {
    /** The 160 panel always shows above the tool tabs. */
    Fixed,

    /** Only the tabs show; a tool's panel floats over the stage on demand (EditorPhoneShort). */
    Floating,
}

/**
 * The editor's layout decisions for one window, as one value both shells read (design system guide
 * 04 "窗口尺寸", Inspector, EditorDesktop, EditorWide, EditorLandscape, EditorPhoneShort; ADR-0026
 * and its amendment as the lead ruled). Pure: built from the window's size in Dp only, never from
 * the platform; density (Touch / Pointer) is not here, it comes from `LocalEwmDensity`.
 *
 * | Window (Dp) | Class | Shell | Inspector | Collapsible | Filmstrip | Dock |
 * |---|---|---|---|---|---|---|
 * | < 600 | Compact | Dock | – | – | under the stage | fixed |
 * | < 600 × < 560 | CompactShort | Dock | – | – | top bar counter | floating |
 * | 600–799, h ≤ 1.3 w | Medium | Dock (A1 off) | – | – | under the stage | fixed |
 * | 600–799, h > 1.3 w | MediumTall | Dock | – | – | under the stage | fixed |
 * | ≥ 600 × < 560 | Short | Rail | S 320, tabbed | – | vertical rail | – |
 * | 800–1279 | Expanded | Inspector | S 320 | yes | under the stage | – |
 * | 1280–1439 | Expanded | Inspector | M 360 | yes | under the stage | – |
 * | 1440–1919 | Wide | Inspector | M 360 | no | under the stage | – |
 * | ≥ 1920 | Wide | Inspector | L 400 | no | under the stage | – |
 *
 * With ADR-0026-A1 signed ([me.rosuh.easywatermark.ui.EDITOR_A1_MEDIUM_USES_INSPECTOR]) Medium
 * becomes Inspector with S 320, collapsible.
 */
@Immutable
data class EditorLayoutSpec(
    val layoutClass: EditorLayoutClass,
    val shell: EditorShellKind,
    /** The inspector's width, or null where there is none (the dock). Short windows always take S. */
    val inspectorWidth: EwmInspectorWidth?,
    /** Whether the five groups' headers fold (windows narrower than `bp-wide` 1440). False for the dock and the tabbed inspector. */
    val inspectorCollapsible: Boolean,
    val filmstrip: EditorFilmstripPlacement,
    /** The phone dock's panel, or null where there is no dock. */
    val dock: EditorDockPlacement?,
) {
    /** "This window uses the inspector" (five groups or tabbed): what `usesLargeScreenDialog` answers. */
    val usesInspector: Boolean get() = shell != EditorShellKind.Dock

    companion object {
        /**
         * The decisions for [layoutClass] in a window [widthDp] wide (the width picks the inspector's
         * width tier: `bp-inspector-m` 1280, `bp-inspector-l` 1920).
         */
        fun of(layoutClass: EditorLayoutClass, widthDp: Float, breakpoint: EwmBreakpoint = EwmBreakpoint.Default): EditorLayoutSpec {
            val shell = when {
                layoutClass == EditorLayoutClass.Short -> EditorShellKind.Rail
                layoutClass.usesInspector -> EditorShellKind.Inspector
                else -> EditorShellKind.Dock
            }
            val width = when {
                shell == EditorShellKind.Dock -> null
                // The tabbed inspector of short windows is always the narrow one (EditorLandscape).
                shell == EditorShellKind.Rail -> EwmInspectorWidth.S
                widthDp >= breakpoint.bpInspectorL.value -> EwmInspectorWidth.L
                widthDp >= breakpoint.bpInspectorM.value -> EwmInspectorWidth.M
                else -> EwmInspectorWidth.S
            }
            return EditorLayoutSpec(
                layoutClass = layoutClass,
                shell = shell,
                inspectorWidth = width,
                inspectorCollapsible = shell == EditorShellKind.Inspector && widthDp < breakpoint.bpWide.value,
                filmstrip = when {
                    layoutClass == EditorLayoutClass.CompactShort -> EditorFilmstripPlacement.TopBarCounter
                    shell == EditorShellKind.Rail -> EditorFilmstripPlacement.VerticalRail
                    else -> EditorFilmstripPlacement.UnderStage
                },
                dock = when {
                    shell != EditorShellKind.Dock -> null
                    layoutClass == EditorLayoutClass.CompactShort -> EditorDockPlacement.Floating
                    else -> EditorDockPlacement.Fixed
                },
            )
        }
    }
}

/** [EditorLayoutSpec] of a window [widthDp] × [heightDp] (an unknown height counts as tall, as in [editorLayoutClass]). */
fun editorLayoutSpec(widthDp: Float, heightDp: Float): EditorLayoutSpec =
    EditorLayoutSpec.of(editorLayoutClass(widthDp, heightDp), widthDp)
