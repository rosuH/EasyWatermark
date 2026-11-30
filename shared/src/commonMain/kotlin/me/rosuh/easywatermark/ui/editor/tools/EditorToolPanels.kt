package me.rosuh.easywatermark.ui.editor.tools

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import me.rosuh.easywatermark.ui.theme.EwmDensity

// The phone editor's tool contract (UI refresh phase 4, ADR-0043).
//
// The shell (`ui/editor/EditorPhoneScreen.kt`) owns the top bar, the stage, the filmstrip, the dock
// with its tabs and states, Back / Esc, and the Content panel's first row (the Text / Sticker
// segmented control). Every tool's own controls come from an implementation of one of the three
// interfaces below, registered in `EditorPhoneToolSet`. Implementations live in
// `ui/editor/tools/<tool>/` and are `object`s whose names the tool set refers to: replace the file,
// keep the object name.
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
     */
    fun expand(list: EditorDockList)

    /** Collapse an expanded list (the shell already does this for its close button, Back, Esc and tab switches). */
    fun collapse()

    /**
     * Enter the typing state: the top bar becomes Cancel · title · Done, the dock becomes the input
     * bar on the keyboard. [text] is the starting draft (and what Cancel restores): the watermark
     * text for [EditorTypingKind.EditWatermark], the template's text for EditTemplate, the watermark
     * text for AddTemplate. From the expanded template list, typing returns to it afterwards.
     * The shell commits on Done: `WatermarkConfigChange.Text`, `onUpdateTemplate` or `onAddTemplate`.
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
