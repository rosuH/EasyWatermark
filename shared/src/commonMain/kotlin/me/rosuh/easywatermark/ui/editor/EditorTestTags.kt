package me.rosuh.easywatermark.ui.editor

/**
 * Test tags of the phone editor shell (UI refresh phase 4). Stable: tests, testmap triggers and
 * agent scripts will match on these once the tools exist. The old phone editor (still behind
 * [EditorShellSwitch]) keeps its own tags until phase 7; what each new tag replaces:
 *
 * | Old tag | New tag |
 * |---|---|
 * | `editorTab-0` (Content) | `editorTool-content` |
 * | `editorTab-1` (Style) | `editorTool-font`, `editorTool-color`, `editorTool-adjust` (Style split by ADR-0043-D3) |
 * | `editorTab-2` (Layout) | `editorTool-tile` |
 * | `editorOption-Text`, `editorControl-Text` | `editorTool-content` → `editorPanel-content` (text mode) |
 * | `editorOption-Icon`, `editorControl-Icon` | `editorTool-content` → `editorPanel-content` (sticker mode), `editorPanel-stickers` |
 * | `editorOption-TextTypeFace`, `editorControl-TextTypeFace` | `editorTool-font` → `editorPanel-font` |
 * | `editorOption-Color`, `editorControl-Color` | `editorTool-color` → `editorPanel-color` |
 * | `editorOption-TextSize` / `Alpha` / `Degree`, `editorControl-…` | `editorTool-adjust` → `editorPanel-adjust` |
 * | `editorOption-TileMode` / `Horizon` / `Vertical`, `editorControl-…` | `editorTool-tile` → `editorPanel-tile` |
 *
 * Controls inside a panel are `editorPanel-<tool>-<control>` ([panelControl]); the tool workers name
 * their controls (e.g. `editorPanel-adjust-size`). Kept as before on the new nodes:
 * `sharedComposeEditorScreen`, `sharedComposeSaveButton`, `sharedComposeAddMoreButton`,
 * `sharedComposeWatermarkPreview`, `editorMainFilmstrip`, `editorPhotoStrip`,
 * `progressiveImportFilmstrip`, `progressiveImportSlot:<id>`, `editorLowResolutionHint`; the
 * preview's own `previewGestureSurface` and `previewWatermarkTarget` are untouched inside it.
 */
object EditorTestTags {
    /** The new phone shell's root (beside `sharedComposeEditorScreen` on the same node). */
    const val Shell = "editorPhoneShell"

    /** The dock (panel or list or input bar, plus the tool tabs). */
    const val Dock = "editorDock"

    /** The typing state's input bar content (the field). */
    const val TypingInput = "editorPanel-typing"

    /** The keyboard-area template list while typing. */
    const val TypingTemplates = "editorPanel-typingTemplates"

    /** The input bar's template-list toggle. */
    const val TypingTemplatesToggle = "editorTypingTemplatesToggle"

    /** Typing top bar: Cancel / Done. */
    const val TypingCancel = "editorTypingCancel"
    const val TypingDone = "editorTypingDone"

    /** The expanded list's close button. */
    const val LibraryClose = "editorDockLibraryClose"

    /** Content's first row, the Text / Sticker segmented control (`editorPanel-content-mode-text`, `-sticker` per segment). */
    const val ContentModeRow = "editorPanel-content-mode"

    /** A panel's notice in the stage band (`EditorStageNotices`). */
    const val StageNotice = "editorStageNotice"

    /** The filmstrip counter in compact short windows' top bar. */
    const val FilmstripCounter = "editorFilmstripCounter"

    /** The About button the phone editor's top bar keeps on Android and iOS (ADR-0046-D4 not implemented). */
    const val AboutButton = "editorAboutButton"

    /** A tool tab. */
    fun tool(tool: EditorTool): String = "editorTool-${tool.key}"

    /** A tool's rest panel. */
    fun panel(tool: EditorTool): String = "editorPanel-${tool.key}"

    /** An expanded list's body (`editorPanel-stickers`, `-fonts`, `-templates`). */
    fun library(list: EditorDockList): String = "editorPanel-${list.key}"

    /** A control inside a tool's panel. */
    fun panelControl(tool: EditorTool, control: String): String = "editorPanel-${tool.key}-$control"
}
