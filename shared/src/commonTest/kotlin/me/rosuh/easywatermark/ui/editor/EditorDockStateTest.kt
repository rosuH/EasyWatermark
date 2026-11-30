package me.rosuh.easywatermark.ui.editor

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template

/** The phone dock state machine (UI refresh 4-0): guide 07, Dock, EditorPhoneShort, EditorPhoneLists. */
class EditorDockStateTest {
    private val rest = EditorDockState()
    private val sticker = EditorDockState(markMode = WatermarkMode.Image)
    private val float = EditorDockState(float = true)

    private fun EditorDockState.then(vararg events: EditorDockEvent) = events.fold(this) { s, e -> s.reduce(e) }

    @Test
    fun catalogOrderAndVisibility() {
        assertEquals(listOf(EditorTool.Content, EditorTool.Font, EditorTool.Color, EditorTool.Adjust, EditorTool.Tile), EditorToolCatalog.order)
        assertEquals(EditorToolCatalog.order, rest.visibleTools)
        assertEquals(listOf(EditorTool.Content, EditorTool.Adjust, EditorTool.Tile), sticker.visibleTools)
        assertEquals(listOf("content", "font", "color", "adjust", "tile"), EditorTool.entries.map { it.key })
    }

    @Test
    fun selectingAToolOnlyChangesTheTool() {
        val s = rest.then(EditorDockEvent.SelectTool(EditorTool.Adjust))
        assertEquals(EditorTool.Adjust, s.tool)
        assertEquals(EditorDockMode.Rest, s.mode)
        assertTrue(s.filmstripVisible)
        assertFalse(s.consumesBack)
    }

    @Test
    fun hiddenToolsAreRefusedInStickerMode() {
        assertEquals(EditorTool.Content, sticker.then(EditorDockEvent.SelectTool(EditorTool.Font)).tool)
        assertEquals(EditorTool.Content, sticker.then(EditorDockEvent.SelectTool(EditorTool.Color)).tool)
        assertEquals(EditorTool.Tile, sticker.then(EditorDockEvent.SelectTool(EditorTool.Tile)).tool)
    }

    @Test
    fun switchingToStickerLeavesAHiddenToolForContent_andKeepsAVisibleOne() {
        val onFont = rest.then(EditorDockEvent.SelectTool(EditorTool.Font), EditorDockEvent.MarkModeChanged(WatermarkMode.Image))
        assertEquals(EditorTool.Content, onFont.tool)
        val onAdjust = rest.then(EditorDockEvent.SelectTool(EditorTool.Adjust), EditorDockEvent.MarkModeChanged(WatermarkMode.Image))
        assertEquals(EditorTool.Adjust, onAdjust.tool)
        // Back to text: the current tool stays (EditorPhoneSticker "切回「文字」").
        assertEquals(EditorTool.Adjust, onAdjust.then(EditorDockEvent.MarkModeChanged(WatermarkMode.Text)).tool)
    }

    @Test
    fun expandingHidesTheFilmstripAndSelectsTheOwner_closeAndBackCollapse() {
        val s = rest.then(EditorDockEvent.SelectTool(EditorTool.Adjust), EditorDockEvent.Expand(EditorDockList.Templates))
        assertEquals(EditorDockMode.Expanded(EditorDockList.Templates), s.mode)
        assertEquals(EditorTool.Content, s.tool)
        assertFalse(s.filmstripVisible)
        assertTrue(s.consumesBack)
        assertEquals(EditorDockMode.Rest, s.then(EditorDockEvent.Collapse).mode)
        assertEquals(EditorDockMode.Rest, s.then(EditorDockEvent.Back).mode)
        assertTrue(s.then(EditorDockEvent.Back).filmstripVisible)
    }

    @Test
    fun anyTabCollapsesAnExpandedList() {
        val fonts = rest.then(EditorDockEvent.Expand(EditorDockList.Fonts))
        assertEquals(EditorTool.Font, fonts.tool)
        val toTile = fonts.then(EditorDockEvent.SelectTool(EditorTool.Tile))
        assertEquals(EditorDockMode.Rest, toTile.mode)
        assertEquals(EditorTool.Tile, toTile.tool)
        val same = fonts.then(EditorDockEvent.SelectTool(EditorTool.Font))
        assertEquals(EditorDockMode.Rest, same.mode)
        assertEquals(EditorTool.Font, same.tool)
    }

    @Test
    fun listsThatDoNotExistInTheModeDoNotOpen_andCloseOnTheSwitch() {
        assertEquals(EditorDockMode.Rest, sticker.then(EditorDockEvent.Expand(EditorDockList.Fonts)).mode)
        assertEquals(EditorDockMode.Rest, sticker.then(EditorDockEvent.Expand(EditorDockList.Templates)).mode)
        assertEquals(EditorDockMode.Rest, rest.then(EditorDockEvent.Expand(EditorDockList.Stickers)).mode)
        val library = sticker.then(EditorDockEvent.Expand(EditorDockList.Stickers))
        assertEquals(EditorDockMode.Expanded(EditorDockList.Stickers), library.mode)
        assertEquals(EditorDockMode.Rest, library.then(EditorDockEvent.MarkModeChanged(WatermarkMode.Text)).mode)
        val fonts = rest.then(EditorDockEvent.Expand(EditorDockList.Fonts), EditorDockEvent.MarkModeChanged(WatermarkMode.Image))
        assertEquals(EditorDockMode.Rest, fonts.mode)
        assertEquals(EditorTool.Content, fonts.tool)
    }

    @Test
    fun typingKeepsTheDraft_cancelAndBackRestore_doneCommitsOnlyNonBlank() {
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "Hello"))
        val session = typing.typing!!
        assertEquals("Hello", session.original)
        assertEquals("Hello", session.draft)
        assertFalse(typing.filmstripVisible)
        assertTrue(typing.consumesBack)
        val edited = typing.then(EditorDockEvent.EditDraft("Hello world"))
        assertEquals("Hello world", edited.typing!!.draft)
        assertEquals("Hello", edited.typing!!.original)
        assertEquals(EditorDockMode.Rest, edited.then(EditorDockEvent.CancelTyping).mode)
        assertEquals(EditorDockMode.Rest, edited.then(EditorDockEvent.Back).mode)
        assertEquals(EditorDockMode.Rest, edited.then(EditorDockEvent.CommitTyping).mode)
        val blank = typing.then(EditorDockEvent.EditDraft("  "))
        assertFalse(blank.typing!!.canCommit)
        assertSame(blank, blank.reduce(EditorDockEvent.CommitTyping))
    }

    @Test
    fun tabsAndListsAreInertWhileTyping() {
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"))
        assertSame(typing, typing.reduce(EditorDockEvent.SelectTool(EditorTool.Tile)))
        assertSame(typing, typing.reduce(EditorDockEvent.Expand(EditorDockList.Fonts)))
        assertSame(typing, typing.reduce(EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "b")))
    }

    @Test
    fun keyboardTemplates_toggle_pickReplacesAndReturnsToKeyboard() {
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"))
        val open = typing.then(EditorDockEvent.ToggleTypingTemplates)
        assertEquals(true, (open.mode as EditorDockMode.Typing).templatesOpen)
        val picked = open.then(EditorDockEvent.PickTemplateWhileTyping("© me"))
        assertEquals(false, (picked.mode as EditorDockMode.Typing).templatesOpen)
        assertEquals("© me", picked.typing!!.draft)
        assertEquals("a", picked.typing!!.original)
        assertEquals(false, (open.then(EditorDockEvent.ShowTypingKeyboard).mode as EditorDockMode.Typing).templatesOpen)
        assertEquals(false, (open.then(EditorDockEvent.ToggleTypingTemplates).mode as EditorDockMode.Typing).templatesOpen)
    }

    @Test
    fun templateTypingFromTheListReturnsToTheList_watermarkTypingReturnsToRest() {
        val template = Template(id = 3, content = "old", creationDate = null, lastModifiedDate = null)
        val list = rest.then(EditorDockEvent.Expand(EditorDockList.Templates))
        val edit = list.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditTemplate(template), "old"))
        assertEquals(list.mode, edit.typing!!.returnTo)
        assertEquals(list.mode, edit.then(EditorDockEvent.EditDraft("new"), EditorDockEvent.CommitTyping).mode)
        assertEquals(list.mode, edit.then(EditorDockEvent.Back).mode)
        val add = list.then(EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "wm"))
        assertEquals(list.mode, add.then(EditorDockEvent.CancelTyping).mode)
        val watermark = list.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "wm"))
        assertEquals(EditorDockMode.Rest, watermark.then(EditorDockEvent.CancelTyping).mode)
    }

    @Test
    fun stickerModeCancelsWatermarkTyping_butNotTemplateTyping() {
        val watermark = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"), EditorDockEvent.MarkModeChanged(WatermarkMode.Image))
        assertEquals(EditorDockMode.Rest, watermark.mode)
        val add = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "a"), EditorDockEvent.MarkModeChanged(WatermarkMode.Image))
        assertTrue(add.mode is EditorDockMode.Typing)
        // The list it came from is gone in sticker mode: it returns to rest.
        val fromList = rest.then(
            EditorDockEvent.Expand(EditorDockList.Templates),
            EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "a"),
            EditorDockEvent.MarkModeChanged(WatermarkMode.Image),
            EditorDockEvent.CancelTyping,
        )
        assertEquals(EditorDockMode.Rest, fromList.mode)
    }

    @Test
    fun backOrder_typingThenExpandedThenNothing() {
        val s = rest.then(
            EditorDockEvent.Expand(EditorDockList.Templates),
            EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "a"),
        )
        val afterTyping = s.then(EditorDockEvent.Back)
        assertEquals(EditorDockMode.Expanded(EditorDockList.Templates), afterTyping.mode)
        val afterList = afterTyping.then(EditorDockEvent.Back)
        assertEquals(EditorDockMode.Rest, afterList.mode)
        assertFalse(afterList.consumesBack)
        assertSame(afterList, afterList.reduce(EditorDockEvent.Back))
    }

    @Test
    fun floatPanel_opensOnATab_closesOnTheSameTabStageAndBack() {
        assertNull(float.selectedTab)
        assertFalse(float.consumesBack)
        val open = float.then(EditorDockEvent.SelectTool(EditorTool.Adjust))
        assertTrue(open.floatOpen)
        assertEquals(EditorTool.Adjust, open.selectedTab)
        assertTrue(open.consumesBack)
        val swapped = open.then(EditorDockEvent.SelectTool(EditorTool.Tile))
        assertTrue(swapped.floatOpen)
        assertEquals(EditorTool.Tile, swapped.tool)
        assertFalse(open.then(EditorDockEvent.SelectTool(EditorTool.Adjust)).floatOpen)
        assertFalse(open.then(EditorDockEvent.StageTapped).floatOpen)
        assertFalse(open.then(EditorDockEvent.Back).floatOpen)
        // The tool is kept when the panel closes.
        assertEquals(EditorTool.Adjust, open.then(EditorDockEvent.StageTapped).tool)
    }

    @Test
    fun floatWindowsExpandInTheDock_andFloatAgainAfterwards() {
        val open = float.then(EditorDockEvent.SelectTool(EditorTool.Font))
        val fonts = open.then(EditorDockEvent.Expand(EditorDockList.Fonts))
        assertFalse(fonts.drawsFloating)
        val back = fonts.then(EditorDockEvent.Collapse)
        assertTrue(back.drawsFloating)
        assertTrue(back.floatOpen)
    }

    @Test
    fun windowChanges_floatStartsClosed_expandedAndTypingSurvive() {
        val adjust = rest.then(EditorDockEvent.SelectTool(EditorTool.Adjust))
        val nowFloat = adjust.then(EditorDockEvent.WindowChanged(float = true))
        assertTrue(nowFloat.float)
        assertFalse(nowFloat.floatOpen)
        assertEquals(EditorTool.Adjust, nowFloat.tool)
        assertSame(nowFloat, nowFloat.reduce(EditorDockEvent.WindowChanged(float = true)))
        val tall = nowFloat.then(EditorDockEvent.SelectTool(EditorTool.Adjust), EditorDockEvent.WindowChanged(float = false))
        assertFalse(tall.float)
        assertEquals(EditorTool.Adjust, tall.selectedTab)
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"), EditorDockEvent.WindowChanged(true))
        assertTrue(typing.mode is EditorDockMode.Typing)
        val expanded = rest.then(EditorDockEvent.Expand(EditorDockList.Fonts), EditorDockEvent.WindowChanged(true))
        assertEquals(EditorDockMode.Expanded(EditorDockList.Fonts), expanded.mode)
    }

    @Test
    fun losingThePhotoCollapsesAndClosesTheFloatPanel_butKeepsTyping() {
        assertEquals(EditorDockMode.Rest, rest.then(EditorDockEvent.Expand(EditorDockList.Fonts), EditorDockEvent.PhotoLost).mode)
        assertFalse(float.then(EditorDockEvent.SelectTool(EditorTool.Tile), EditorDockEvent.PhotoLost).floatOpen)
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"), EditorDockEvent.EditDraft("ab"), EditorDockEvent.PhotoLost)
        assertEquals("ab", typing.typing!!.draft)
    }

    @Test
    fun phoneShellIsForTheStackOnly_andTheSwitchForcesTheOldEditor() {
        assertTrue(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Compact, legacy = false))
        assertTrue(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Medium, legacy = false))
        assertFalse(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Expanded, legacy = false))
        assertFalse(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Wide, legacy = false))
        assertFalse(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Compact, legacy = true))
        assertTrue(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.CompactShort, legacy = false))
        assertTrue(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.MediumTall, legacy = false))
        assertFalse(usesPhoneEditorShell(me.rosuh.easywatermark.ui.EditorLayoutClass.Short, legacy = false))
        // UI refresh phase 5: the switch forces the old code on inspector windows too.
        assertEquals(EditorShellKind.Inspector, editorShellFor(me.rosuh.easywatermark.ui.EditorLayoutClass.Expanded, legacy = false))
        assertEquals(EditorShellKind.Rail, editorShellFor(me.rosuh.easywatermark.ui.EditorLayoutClass.Short, legacy = false))
        assertEquals(null, editorShellFor(me.rosuh.easywatermark.ui.EditorLayoutClass.Wide, legacy = true))
        assertFalse(EditorShellSwitch.forceLegacyEditor, "the new shell is the default")
    }

    /** Phase 4-Z item 19: no list without a ready photo (only Pending / Failed import slots); losing it collapses, typing stays. */
    @Test
    fun listsNeedAReadyPhoto() {
        val pending = rest.then(EditorDockEvent.PhotoReadyChanged(false))
        assertEquals(EditorDockMode.Rest, pending.then(EditorDockEvent.Expand(EditorDockList.Templates)).mode)
        val open = rest.then(EditorDockEvent.Expand(EditorDockList.Fonts))
        assertEquals(EditorDockMode.Rest, open.then(EditorDockEvent.PhotoReadyChanged(false)).mode)
        val typing = rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"), EditorDockEvent.PhotoReadyChanged(false))
        assertEquals("a", typing.typing!!.draft)
        assertEquals(
            EditorDockMode.Expanded(EditorDockList.Templates),
            pending.then(EditorDockEvent.PhotoReadyChanged(true), EditorDockEvent.Expand(EditorDockList.Templates)).mode,
        )
    }

    /** Phase 4-Z item 11: the dock state round-trips through saved-instance values, an unfinished draft included. */
    @Test
    fun savedStateRoundTrips() {
        val template = Template(7, "Old text", kotlin.time.Instant.fromEpochMilliseconds(1_000), kotlin.time.Instant.fromEpochMilliseconds(2_000))
        val states = listOf(
            rest,
            rest.then(EditorDockEvent.SelectTool(EditorTool.Adjust)),
            rest.then(EditorDockEvent.Expand(EditorDockList.Fonts)),
            sticker.then(EditorDockEvent.Expand(EditorDockList.Stickers)),
            float.then(EditorDockEvent.SelectTool(EditorTool.Tile)),
            rest.then(EditorDockEvent.EnterTyping(EditorTypingKind.EditWatermark, "a"), EditorDockEvent.EditDraft("a\nb"), EditorDockEvent.ToggleTypingTemplates),
            rest.then(
                EditorDockEvent.Expand(EditorDockList.Templates),
                EditorDockEvent.EnterTyping(EditorTypingKind.EditTemplate(template), "Old text"),
                EditorDockEvent.EditDraft("New text"),
            ),
            rest.then(EditorDockEvent.Expand(EditorDockList.Templates), EditorDockEvent.EnterTyping(EditorTypingKind.AddTemplate, "")),
            rest.then(EditorDockEvent.PhotoReadyChanged(false)),
        )
        states.forEach { state ->
            assertEquals(state, editorDockStateFromSaveable(state.toSaveable()), "round trip of $state")
        }
        // Through the controller's saver too (what rememberEditorDockController saves and restores).
        val typing = states[6]
        val scope = androidx.compose.runtime.saveable.SaverScope { true }
        val saved = with(EditorDockControllerSaver) { scope.save(EditorDockController(typing)) }!!
        assertEquals(typing, EditorDockControllerSaver.restore(saved)!!.state)
        // Something that is not a saved dock state starts fresh.
        assertNull(editorDockStateFromSaveable(listOf("nonsense")))
        assertNull(editorDockStateFromSaveable(rest.toSaveable().toMutableList().also { it[1] = "no-such-tool" }))
    }

    /** Phase 4-Z item 9: the old editor's store-capture tab and option name the tool holding that control now. */
    @Test
    fun storeCaptureHooksMapToTools() {
        assertNull(me.rosuh.easywatermark.ui.storeCaptureTool(0, 0))
        assertEquals(EditorTool.Content, me.rosuh.easywatermark.ui.storeCaptureTool(0, 1))
        assertEquals(
            listOf(EditorTool.Tile, EditorTool.Adjust, EditorTool.Font, EditorTool.Color, EditorTool.Adjust, EditorTool.Adjust),
            (0..5).map { me.rosuh.easywatermark.ui.storeCaptureTool(1, it) },
        )
        assertEquals(EditorTool.Tile, me.rosuh.easywatermark.ui.storeCaptureTool(2, 1))
        assertNull(me.rosuh.easywatermark.ui.storeCaptureTool(1, 9))
    }
}
