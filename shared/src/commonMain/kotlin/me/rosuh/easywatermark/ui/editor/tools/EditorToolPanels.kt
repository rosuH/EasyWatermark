package me.rosuh.easywatermark.ui.editor.tools

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.editor.EditorDockList
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.EditorTypingKind
import me.rosuh.easywatermark.ui.editor.EditorTypingSession
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.kit.containers.EwmInspectorWidth
import me.rosuh.easywatermark.ui.theme.EwmDensity

// The editor's tool contract (UI refresh phase 4, ADR-0043; phase 5: the inspector groups).
//
// The shells (`ui/editor/EditorPhoneScreen.kt` for the phone dock, `ui/editor/EditorInspectorScreen.kt`
// for windows that use the inspector) own the bars, the stage, the filmstrip, the dock or the
// inspector frame with its tabs, groups, pages and states, Back / Esc, and the Content tool's
// Text / Sticker segmented control (the dock panel's first row, the inspector group's title row).
// Every tool's own controls come from an implementation of the interfaces below: the dock's
// [EditorToolPanel], [EditorDockLibraryPanel] and [EditorTypingPanel], registered in
// `EditorPhoneToolSet`, and the inspector's [EditorInspectorGroup], registered in
// `EditorInspectorToolSet`. Implementations live in `ui/editor/tools/<tool>/` and are `object`s
// whose names the tool sets refer to: replace the file, keep the object name.
//
// Where the two meet: the short window's tabbed inspector (ADR-0026-A2) shows the dock panels
// ([EditorToolPanel]) one at a time and every expanded list as an inspector page; the five-group
// inspector shows [EditorInspectorGroup]s and the lists as [EditorInspectorGroup.listPresentation]
// says. Typing ([EditorDockActions.enterTyping]) is an inspector page on both inspectors.
//
// A panel sees only [EditorToolPanelContext]: never the Session, a ViewModel or a host type. It
// writes through [EditorToolEvents] (the same typed `WatermarkConfigChange` and template / font
// callbacks the old editor used) and moves the dock through [EditorDockActions]. It reads the
// design tokens from `EwmTheme` / `LocalEwmDensity` and builds from `ui/kit` only.

/**
 * What a panel may read, rebuilt by the shell on every recomposition of the dock. Read-only: every
 * change goes out through [events] or [dock].
 */
@Stable
class EditorToolPanelContext(
    /**
     * The watermark as the host holds it now (text, size, colour, mode, font, tile mode…), already
     * including every change a panel has sent. While typing, the typed text is in
     * [EditorDockActions.typing], not here: nothing is written before Done.
     */
    val waterMark: WaterMark,
    /** Saved templates in the host's order. The shell asks the host to load them while it is shown, so the list is live. */
    val templates: List<Template>,
    /**
     * The font list's state as the host's `FontPanelSession` publishes it: the current font's name,
     * the supported weights (`supportedStyles`), the system and imported lists, search, import
     * progress. Send [FontPanelEvent]s through [EditorToolEvents.onFontPanelEvent]; send
     * `FontPanelEvent.Open` once each time the font list opens (it loads the system list lazily).
     */
    val fontPanel: FontPanelUiState,
    /** Touch (Android, iOS) or Pointer (Desktop). The same as `LocalEwmDensity.current`, passed for plain functions. */
    val density: EwmDensity,
    /** The window's height; the shell already sizes the expanded dock and the keyboard-area list from it. */
    val windowHeight: Dp,
    /**
     * Whether the Tile panel's horizontal and vertical gap sliders take input. Always true for now:
     * the lead ruled that ADR-0043-D4 (disable them in Single) is not implemented until signed.
     */
    val gapSlidersEnabled: Boolean,
    /** Moves the dock: open a list, enter typing, edit the draft, add a back layer. */
    val dock: EditorDockActions,
    /** Writes: watermark changes, templates, fonts, clearing the sticker. */
    val events: EditorToolEvents,
    /** The stage's notice band, for transient notices a panel must never hold. */
    val stageNotices: EditorStageNotices,
    /** Transitional host slots from the old editor; see [EditorHostOptionSlots]. */
    val hostSlots: EditorHostOptionSlots,
    /** The host's sticker library (user stickers, apply, import, delete, reload) for the sticker panels; added by worker 4D. */
    val stickers: EditorStickerBinding = EditorStickerBinding.Empty,
    /**
     * What a panel remembers across leaving composition for the rest of the editor session (the
     * Color panel's custom well). The shell passes one per editor; never saved or persisted.
     */
    val memory: EditorSessionMemory = EditorSessionMemory(),
    /**
     * The five-group inspector's extras for an [EditorInspectorGroup], or null: always null in the
     * phone dock and in the short window's tabbed inspector (those show the dock panels). Added in
     * phase 5; a dock panel never needs it.
     */
    val inspector: EditorInspectorActions? = null,
)

/**
 * Panel state that must outlive the panel's composition (a tool switch, an expanded list) for the
 * editor session, held by the shell's dock controller. Not in the Session, not persisted.
 */
@Stable
class EditorSessionMemory {
    /**
     * The Color panel's custom well: the last custom colour (opaque ARGB), so preset → another tool
     * → back still finds it (ColorSwatches "自定义格"); null until there is one.
     */
    var customColor: Int? by mutableStateOf(null)

    /**
     * Whether the inspector's Color group shows its ColorPicker (EditorDesktopColor: the inspector
     * remembers it for the editor session). Kept here, not in the group, so folding the group, a
     * photo switch and a window crossing a breakpoint (phone dock and back) keep it.
     */
    var colorPickerOpen: Boolean by mutableStateOf(false)
}

/**
 * The editor's writes, passed through unchanged from the host's `EditorScreen` arguments. Call them
 * from the UI thread in response to the user; none of them changes the dock.
 */
@Stable
class EditorToolEvents(
    /**
     * Any watermark change (`TextSize`, `AlphaPercent`, `Degree`, `Color`, `TextStyle`, `Typeface`,
     * `TileMode`, `HorizontalGap`, `VerticalGap`, `Icon`, `MarkMode`, …). Slider panels may send every
     * frame: the host conflates persistence. Never send `Text` while typing (the shell sends it on Done).
     * The inspector's Content group text field is not the typing state: it may send `Text` on every
     * change, as today's inline inspector field does (hosts apply `Text` outside the slider queue).
     */
    val onConfigChange: (WatermarkConfigChange) -> Unit,
    /** A template chip or row was tapped outside typing: the host replaces the watermark text, no confirm (ADR-0046-D8 as ruled). */
    val onUseTemplate: (Template) -> Unit,
    /** Add a template with this text. The shell calls it on Done of [EditorTypingKind.AddTemplate]; a panel normally does not. */
    val onAddTemplate: (String) -> Unit,
    /** Save an edited template. The shell calls it on Done of [EditorTypingKind.EditTemplate]. */
    val onUpdateTemplate: (Template) -> Unit,
    /** Delete a template; confirm first with the kit `EwmDialog` ("Delete this template?"). */
    val onDeleteTemplate: (Template) -> Unit,
    /** Font list events (select, search, source, import folder, open). The host routes import to its picker. */
    val onFontPanelEvent: (FontPanelEvent) -> Unit,
    /** The sticker "None": remove the sticker and draw no watermark. */
    val onClearWatermark: () -> Unit,
)

/**
 * The old editor's host-provided option slots, passed through so the sticker and colour workers can
 * reuse today's host plumbing (Android's sticker import launcher and MediaStore writes, the built-in
 * PNG persistence) until the sticker data model replaces them. Transitional: expect them to be
 * removed when that model lands. They are composables the host built for the old 96 dp panel;
 * do not rely on how they lay out.
 */
@Stable
class EditorHostOptionSlots(
    /** Host colour control (Android: the native colour dialog row). Emits ARGB ints. */
    val colorOption: @Composable (modifier: Modifier, waterMark: WaterMark, onColor: (Int) -> Unit) -> Unit,
    /** Host sticker control (rail, import, built-ins, the old docked sheet). Emits the applied sticker's ref. */
    val iconOption: @Composable (modifier: Modifier, waterMark: WaterMark, onIcon: (MediaRef) -> Unit) -> Unit,
)

/**
 * Transient notices go to the stage's bottom band, never into the fixed panel (ADR-0043-D2, guide
 * 07): today the Font panel's `font_style_normalized` ("This font does not support the previous
 * style. Style was set to Normal."). One notice at a time; while shown it stands where the low-resolution
 * notice sits. The shell implements it; panels call it.
 */
@Stable
interface EditorStageNotices {
    /** Show [text] as a dismissible Hint in the stage band, replacing any notice shown before. */
    fun show(text: String)

    /** Remove the notice (the font or the weight changed again). The Hint's own close also removes it. */
    fun clear()
}

/**
 * What a panel may do to the dock. The shell's dock controller implements it; panels only call it.
 * Every call is a no-op where it does not apply (for example [expand] while typing).
 */
@Stable
interface EditorDockActions {
    /** The current tool (the one whose panel is shown or was last shown). */
    val tool: EditorTool

    /** The list the dock is expanded into, or null at rest and while typing. */
    val expandedList: EditorDockList?

    /** The typing session while the dock is typing, else null. Read [EditorTypingSession.draft] for the input bar's text. */
    val typing: EditorTypingSession?

    /** Whether the keyboard-area template list is open (typing only). */
    val typingTemplatesOpen: Boolean

    /**
     * Grow the dock upward into [list] (template-list button, font row, the sticker strip's "All").
     * The filmstrip hides; the photo shrinks above and keeps updating. Ignored unless at rest, or
     * when the list does not exist in the current mode (fonts and templates in sticker mode).
     *
     * On inspector windows the same call opens the list where that window shows it: the tabbed
     * inspector always as a page over the column; the five-group inspector as its owner group's
     * [EditorInspectorGroup.listPresentation] says (a drill-in page the shell draws from the same
     * [EditorDockLibraryPanel], or the group's own Popover while [expandedList] is [list]).
     */
    fun expand(list: EditorDockList)

    /**
     * Collapse an expanded list (the shell already does this for its close button, Back, Esc and tab
     * switches). On inspector windows: close the list's page, or the group's Popover (call it from
     * the Popover's `onDismissRequest`).
     */
    fun collapse()

    /**
     * Enter the typing state: the top bar becomes Cancel · title · Done, the dock becomes the input
     * bar on the keyboard. [text] is the starting draft (and what Cancel restores): the watermark
     * text for [EditorTypingKind.EditWatermark], the template's text for EditTemplate, the watermark
     * text for AddTemplate. From the expanded template list, typing returns to it afterwards.
     * The shell commits on Done: `WatermarkConfigChange.Text`, `onUpdateTemplate` or `onAddTemplate`.
     * On inspector windows the typing state is an inspector page (‹ = Cancel, Done in its foot) with
     * [EditorTypingPanel.Input] and the template list under it.
     */
    fun enterTyping(kind: EditorTypingKind, text: String)

    /** The input bar's text changed. Call on every change; the shell keeps the draft. */
    fun editDraft(text: String)

    /** A template picked in the keyboard-area list: replaces the draft and returns to the keyboard (no confirm). */
    fun pickTemplateWhileTyping(text: String)

    /** Close the keyboard-area template list and return to the keyboard (a tap on the input field). Focus the field yourself. */
    fun showTypingKeyboard()

    /**
     * A back layer above the dock's own: while composed and [enabled], system Back and Esc call
     * [onBack] instead of collapsing the dock. For states inside a panel or list that Back must
     * leave first (sticker manage mode, a pending in-list editor). The latest enabled layer wins.
     */
    @Composable
    fun BackLayer(enabled: Boolean, onBack: () -> Unit)
}

/**
 * A tool's rest panel: its rows inside the dock's fixed panel (`dock-panel` 160 = three 48 rows plus
 * `space-8` above and below; the side gutter is already applied). Build each row with the kit's
 * `EwmDockRow(span = Single | Double | LastWithScale)`; at most three rows, two for the Content
 * bodies (the shell draws Content's first row, the Text / Sticker segmented control, above them).
 * Never put transient notices here, never grow the panel: what does not fit goes into a list
 * ([EditorDockActions.expand]). Tag the controls `EditorTestTags.panelControl(tool, name)`.
 *
 * Called by the shell inside the dock's panel frame whenever the panel is the current one (and while
 * it fades out after a switch), and inside the floating panel of short windows.
 */
interface EditorToolPanel {
    @Composable
    fun ColumnScope.Rows(context: EditorToolPanelContext)
}

/**
 * An expanded list (sticker library, font list, template list): the dock grown upward. The shell
 * draws the dock's header row (title, [HeaderActions], the close button) and gives [Body] the rest
 * of the fixed library height with the side gutter and bottom padding applied.
 *
 * [S] is the list's own UI state (search query, manage selection, an open confirm…), created once per
 * opening by [rememberState] and handed to every other member so the header and the body agree. The
 * shell calls [rememberState] first, inside the expanded branch, so the state starts fresh each time
 * the list opens.
 */
interface EditorDockLibraryPanel<S> {
    /** Called once per opening, before the others. Return `Unit` when the list has no state. */
    @Composable
    fun rememberState(context: EditorToolPanelContext): S

    /** The header title ("Stickers", "Font", "Template list"). */
    @Composable
    fun title(context: EditorToolPanelContext, state: S): String

    /** The close button's accessible name ("Close sticker panel", "Close font panel", "Close template list"). */
    @Composable
    fun closeLabel(context: EditorToolPanelContext, state: S): String

    /** True while the body pins a foot of its own at the bottom (sticker manage mode's delete button): the shell drops the body's bottom padding. */
    @Composable
    fun pinsFoot(context: EditorToolPanelContext, state: S): Boolean

    /** IconButtons before the close button: the sticker pencil, the template +. Empty for the font list. */
    @Composable
    fun RowScope.HeaderActions(context: EditorToolPanelContext, state: S)

    /**
     * A header that replaces the whole row (title, [HeaderActions] and the shell's close button), or
     * null for the usual row: the sticker library's manage bar (ADR-0041-A6). The shell still owns
     * Back / Esc and the close button's tag while the usual row shows.
     */
    @Composable
    fun header(context: EditorToolPanelContext, state: S): (@Composable RowScope.() -> Unit)? = null

    /** The list itself. It gets a bounded height and must scroll itself (lazy list or grid, or `verticalScroll`). */
    @Composable
    fun ColumnScope.Body(context: EditorToolPanelContext, state: S)

    /**
     * An optional foot under the body that never scrolls with it, or null (the default): the font
     * list's "Import from folder" with its progress (ADR-0035-A2). The phone dock draws it under the
     * body (`space-16` above it); the inspector's drill-in page puts it in the page frame's footer
     * (`line` above, `space-12` top, gutter around: EditorTablet "底部"). Called by the shell after
     * [rememberState], on every recomposition of the opened list.
     */
    @Composable
    fun foot(context: EditorToolPanelContext, state: S): (@Composable ColumnScope.() -> Unit)? = null
}

/**
 * The typing state's content. The shell draws the typing top bar (Cancel · title · Done, Done
 * disabled while the draft is blank), the template-list toggle at the input bar's start, and the
 * keyboard-area frame (the keyboard's last height, top hairline, scrolling, safe-area padding).
 */
interface EditorTypingPanel {
    /**
     * The input bar's field: the kit `EwmTextField` with [session]'s draft, sending every change to
     * [EditorDockActions.editDraft]; Return inserts a line break; three lines, then it scrolls inside.
     * Request focus (and the keyboard) when it enters composition and when the keyboard-area list
     * closes; a tap on it while the list is open calls [EditorDockActions.showTypingKeyboard].
     */
    @Composable
    fun Input(context: EditorToolPanelContext, session: EditorTypingSession)

    /**
     * The template list where the keyboard was (the shell scrolls it). A row replaces the draft
     * through [EditorDockActions.pickTemplateWhileTyping]; no edit or delete here.
     */
    @Composable
    fun ColumnScope.KeyboardTemplates(context: EditorToolPanelContext, session: EditorTypingSession)
}

/**
 * How the five-group inspector shows an expanded list ([EditorDockActions.expand]) of a group
 * (design system Inspector, EditorDesktopFonts, EditorTablet, ADR-0026-A7, ADR-0035-A1/A2). The
 * tabbed inspector of short windows ignores it: there every list is a page.
 */
enum class EditorInspectorListPresentation {
    /**
     * A drill-in page over the groups, drawn by the shell from the dock's [EditorDockLibraryPanel]
     * for the list (bar with ‹ and the panel's title and header actions, the panel's body). ‹,
     * system Back and Esc close it; the groups come back at the scroll position they had. The
     * default, and the touch font list (ADR-0035-A2).
     */
    Page,

    /**
     * The group always shows the list itself, inline in its rows (the template list under the
     * text field, ADR-0026-A7; the whole sticker library, ADR-0041). The shell never keeps the
     * dock expanded into it: when a list arrives expanded (a phone window grew into an inspector
     * window), it collapses at once and scrolls the group into view.
     */
    Inline,

    /**
     * The group draws the list as its own `EwmPopover` anchored to the row that opened it, open
     * while [EditorDockActions.expandedList] is the list, closed through
     * [EditorDockActions.collapse] (the Popover's `onDismissRequest`). The pointer font list
     * (ADR-0035-A1, EditorDesktopFonts). The shell draws nothing for it.
     */
    Popover,
}

/**
 * What a group in the five-group inspector may ask of the inspector beyond [EditorDockActions].
 * The inspector shell implements it and passes it as [EditorToolPanelContext.inspector]; groups
 * only call it.
 */
@Stable
interface EditorInspectorActions {
    /**
     * The inspector's width (S 320 for windows 600–1279, M 360 to 1919, L 400 from 1920; guide 04).
     * The colour group reads it: its hex field wraps to the next row in S (EditorDesktopColor).
     */
    val width: EwmInspectorWidth

    /**
     * Attach it to the Content group's watermark text field (`Modifier.focusRequester(it)`). The
     * shell requests focus when a second tap on the selected text watermark asks to edit the text
     * (ADR-0040-A5 on inspector windows), after unfolding the Content group and scrolling it into
     * view. Without a field attached the shell falls back to the typing page.
     */
    val textFieldFocus: FocusRequester

    /**
     * Another control is about to replace the watermark text with [text] (a template applied, the
     * stage's remove target): the Content group's text field takes it at once and drops the edits it
     * has sent and not seen back, so the replacement wins over them. Call it just before sending.
     */
    fun replaceWatermarkText(text: String)

    /** The Content group's text field hears every [replaceWatermarkText] through [onReplace] while composed. */
    @Composable
    fun WatermarkTextReplacements(onReplace: (String) -> Unit)

    /** Scroll the inspector so [tool]'s group header stands at the top (or as far as it can go), unfolding it. */
    fun reveal(tool: EditorTool)

    /**
     * True once after the user switched Content to Sticker with the shell's Text / Sticker control,
     * and once for the editor's first showing of the inspector in sticker mode (ADR-0041-A7);
     * reading it clears it. Unfolding a group, scrolling, a page closing and a window crossing a
     * breakpoint never set it, and folding the Content group drops a pending one. The sticker group
     * reads it as it enters composition to decide whether to reveal the applied sticker's row.
     */
    fun takeStickerReveal(): Boolean

    /**
     * Jump (never animated) the inspector's groups so the span [top]..[bottom] of [node] (a layout
     * inside [tool]'s group, in its own pixels) shows in full with half its height above it, where
     * the room allows (StickerGrid "打开时看得见正在用的"); nothing when it already shows in full.
     */
    fun revealInGroup(tool: EditorTool, node: LayoutCoordinates, top: Float, bottom: Float)

    /**
     * A foot pinned to the bottom of the inspector, under the scrolling groups, while composed and
     * [enabled] (sticker manage mode's 删除（n）, EditorDesktopSticker). The latest enabled foot wins.
     * [content] is drawn in the shell's `EwmInspectorFooter` (gutter, `line` above), not where this
     * is called; read state through it, do not lay out around it.
     */
    @Composable
    fun PinnedFoot(enabled: Boolean, content: @Composable ColumnScope.() -> Unit)
}

/**
 * A tool's group in the five-group inspector (design system Inspector, EditorDesktop,
 * EditorDesktopInspector, EditorTablet, EditorFold, EditorWide; ADR-0026-A4). The shell draws the
 * group's title row (the tool's glyph and name as on its tab, the fold caret below 1440, and for
 * Content the Text / Sticker segmented control at its end), the `line` between groups, the gutter
 * (`space-12` pointer, `space-16` touch) and the `space-4` row gap; the group fills the rows under
 * the title.
 *
 * Called by the shell for every visible tool, in tab order, while the group is unfolded: Content,
 * Font, Color, Adjust, Tile (Font and Color only in text mode; Content's body is the text or the
 * sticker implementation by the watermark mode). [EditorToolPanelContext.inspector] is never null
 * here.
 */
interface EditorInspectorGroup {
    /**
     * The group's way of working at the end of its title row, still shown and usable while the
     * group is folded: `EwmSegmentedControl(fill = false)`. Tile's 重复 / 单个; Content's 文字 / 贴纸
     * is the shell's. Default: nothing. Called by the shell inside the title row on every
     * recomposition of the inspector.
     */
    @Composable
    fun RowScope.HeaderTrailing(context: EditorToolPanelContext) {}

    /**
     * The rows under the title: `EwmInspectorRow`s (controls that bring their name fill the row
     * with `weight(1f)`; the others follow an `EwmInspectorLabel`), `EwmInspectorSubhead` (模板列表
     * with its +), `EwmInspectorList` (at most five rows, scrolls inside). No row limit, no fixed
     * height: the inspector scrolls. Tag controls `EditorTestTags.panelControl(tool, name)`, the
     * same names as in the tool's dock panel where the control is the same.
     */
    @Composable
    fun ColumnScope.Rows(context: EditorToolPanelContext)

    /**
     * How [list] (one this group owns: Templates and Stickers for Content, Fonts for Font) shows
     * when expanded on this window's [density]. Called by the shell whenever the dock is expanded
     * into [list] on a five-group inspector. Default [EditorInspectorListPresentation.Page].
     */
    fun listPresentation(list: EditorDockList, density: EwmDensity): EditorInspectorListPresentation =
        EditorInspectorListPresentation.Page
}
