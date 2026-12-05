@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onChildAt
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.kit.containers.EwmDock
import me.rosuh.easywatermark.ui.kit.containers.EwmDockState
import me.rosuh.easywatermark.ui.kit.containers.EwmToolTab
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionGlyphTag
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionKind
import me.rosuh.easywatermark.ui.kit.content.EwmStickerActionTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGrid
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridItem
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLabels
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridLayout
import me.rosuh.easywatermark.ui.kit.content.EwmStickerGridTile
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTileShape
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChip
import me.rosuh.easywatermark.ui.kit.inputs.EwmChoiceChips
import me.rosuh.easywatermark.ui.kit.inputs.EwmSliderDefaults
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/** The kit hooks and fixes of phase 4-Z (Z1). */
class KitPhase4ZFixesUiTest {
    private val labels = EwmStickerGridLabels("No sticker", "Import image", "All stickers", "All stickers", "Mine", "Built-in")
    private val builtIns = List(16) { EwmStickerGridItem("b$it", "Built-in $it", null, familyStart = it % 4 == 0) }

    /**
     * Item 3: the special tiles' names fit the 64-high row tile (StickerTile): English two-word names
     * and a long German one at a 48 wide tile stay inside the cell and above the selection bar.
     */
    @Test
    fun actionTileNames_fitTheRowTile_aboveTheSelectionBar() {
        val names = listOf("No sticker", "Import image", "All stickers", "Bild importieren")
        listOf(48.dp, 60.dp).forEach { width ->
            runKitTest(content = {
                Row {
                    names.forEachIndexed { i, name ->
                        EwmStickerActionTile(
                            EwmStickerActionKind.entries[i % 3], name, {}, Modifier.width(width).testTag("tile$i"),
                            selected = i == 0, shape = EwmStickerTileShape.Row,
                        )
                    }
                }
            }) {
                names.forEachIndexed { i, name ->
                    val tile = onNodeWithTag("tile$i").getBoundsInRoot()
                    val text = onNode(hasText(name) and hasAnyAncestor(hasTestTag("tile$i")), useUnmergedTree = true).getBoundsInRoot()
                    assertEquals(64.dp, tile.height, "the row tile keeps its height")
                    assertTrue(text.top >= tile.top, "$name at $width: $text in $tile")
                    // The bar is space-4 above the bottom edge: the name ends above it.
                    assertTrue(text.bottom <= tile.bottom - 4.dp - 2.dp, "$name at $width runs into the bar: $text in $tile")
                }
            }
        }
    }

    /**
     * The special tiles' glyphs share one top however many lines their names take, and a name stays
     * inside its tile (never wider than it), under its glyph: a 390 phone's five-tile row with one name
     * forced onto two lines, and the row tile at its narrowest.
     */
    @Test
    fun actionTileGlyphs_keepOneTop_whenANameTakesTwoLines() {
        val long = "Bild aus Dateien importieren"
        val names = listOf("None", long, "All stickers")
        listOf(358.dp, 48.dp * 3 + 16.dp).forEach { rowWidth ->
            runKitTest(size = DpSize(390.dp, 200.dp), content = {
                Row(Modifier.width(rowWidth), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    names.forEachIndexed { i, name ->
                        EwmStickerActionTile(
                            EwmStickerActionKind.entries[i], name, {}, Modifier.weight(1f).testTag("tile$i"),
                            selected = i == 0, shape = EwmStickerTileShape.Row,
                        )
                    }
                    // The two sticker cells of the five-tile row (empty: only the width matters).
                    if (rowWidth > 300.dp) repeat(2) { Box(Modifier.weight(1f)) }
                }
            }) {
                val texts = names.mapIndexed { i, name ->
                    onNode(hasText(name) and hasAnyAncestor(hasTestTag("tile$i")), useUnmergedTree = true).getBoundsInRoot()
                }
                assertTrue(texts[1].height > texts[0].height, "the long name should take two lines: ${texts[1]} vs ${texts[0]}")
                val glyphTops = names.indices.map { i ->
                    val tile = onNodeWithTag("tile$i").getBoundsInRoot()
                    val glyph = onNode(hasTestTag(EwmStickerActionGlyphTag) and hasAnyAncestor(hasTestTag("tile$i")), useUnmergedTree = true)
                        .getBoundsInRoot()
                    val text = texts[i]
                    assertTrue(text.left >= tile.left && text.right <= tile.right, "${names[i]} at $rowWidth is wider than its tile: $text in $tile")
                    assertTrue(text.top >= glyph.bottom, "${names[i]} at $rowWidth runs into its glyph: $text under $glyph")
                    assertTrue(text.bottom <= tile.bottom - 4.dp - 2.dp, "${names[i]} at $rowWidth runs into the bar: $text in $tile")
                    glyph.top
                }
                assertEquals(1, glyphTops.distinct().size, "the glyphs share one top at $rowWidth: $glyphTops")
            }
        }
    }

    /**
     * The library's square cells (the inspector: Pointer, 288 wide) keep 无's and 导入's glyphs level
     * when 导入's name takes two lines and 无's one.
     */
    @Test
    fun libraryActionGlyphs_keepOneTop_whenANameTakesTwoLines() {
        val tag: (EwmStickerGridTile) -> String = { tile ->
            when (tile) {
                EwmStickerGridTile.None -> "none"
                EwmStickerGridTile.Import -> "import"
                EwmStickerGridTile.All -> "all"
                is EwmStickerGridTile.Sticker -> "s-${tile.key}"
            }
        }
        val long = EwmStickerGridLabels("None", "Bild aus Dateien importieren", "All", "All stickers", "Mine", "Built-in")
        runKitTest(theme = KitTheme.DarkPointer, size = DpSize(288.dp, 600.dp), content = {
            EwmStickerGrid(
                mine = emptyList(), builtIns = builtIns, applied = null, labels = long,
                onApply = {}, onClear = {}, onImport = {}, modifier = Modifier.width(288.dp), itemTestTag = tag,
            )
        }) {
            fun text(name: String, tile: String) = onNode(hasText(name) and hasAnyAncestor(hasTestTag(tile)), useUnmergedTree = true).getBoundsInRoot()
            fun glyph(tile: String) = onNode(hasTestTag(EwmStickerActionGlyphTag) and hasAnyAncestor(hasTestTag(tile)), useUnmergedTree = true)
                .getBoundsInRoot()
            val none = text("None", "none")
            val import = text(long.import, "import")
            assertTrue(import.height > none.height, "the long name should take two lines: $import vs $none")
            assertEquals(glyph("none").top, glyph("import").top, "无 and 导入 keep one glyph top")
            val tile = onNodeWithTag("import").getBoundsInRoot()
            assertTrue(import.left >= tile.left && import.right <= tile.right && import.bottom <= tile.bottom, "$import in $tile")
        }
    }

    /** Item 8: the grid tags every tile (special ones too) in both layouts; `enabled = false` makes them inert. */
    @Test
    fun stickerGrid_tagsEveryTile_andDisabledIsInert() {
        val tag: (EwmStickerGridTile) -> String = { tile ->
            when (tile) {
                EwmStickerGridTile.None -> "none"
                EwmStickerGridTile.Import -> "import"
                EwmStickerGridTile.All -> "all"
                is EwmStickerGridTile.Sticker -> "s-${tile.key}"
            }
        }
        runKitTest(size = DpSize(390.dp, 800.dp), content = {
            EwmStickerGrid(
                mine = emptyList(), builtIns = builtIns, applied = null, labels = labels,
                onApply = {}, onClear = {}, onImport = {}, itemTestTag = tag, enabled = false,
            )
        }) {
            listOf("none", "import", "s-b0", "s-b15").forEach { onNodeWithTag(it).assertExists() }
            // The tag sits on the tile's frame; the cell inside carries the input semantics.
            onNodeWithTag("none").onChildAt(0).assertIsNotEnabled()
            onNodeWithTag("s-b3").onChildAt(0).assertIsNotEnabled()
        }
        runKitTest(size = DpSize(390.dp, 200.dp), content = {
            EwmStickerGrid(
                mine = emptyList(), builtIns = builtIns, applied = null, labels = labels,
                onApply = {}, onClear = {}, onImport = {}, layout = EwmStickerGridLayout.Row, itemTestTag = tag,
            )
        }) {
            listOf("none", "import", "all", "s-b0").forEach { onNodeWithTag(it).assertExists() }
        }
    }

    /**
     * Item 8: an applied key that no tile holds ends the opening's reveal at once, so a later tap on a
     * sticker far down never scrolls the library (choosing never scrolls).
     */
    @Test
    fun stickerGrid_revealEndsWhenTheAppliedKeyHasNoTile() {
        var applied by mutableStateOf<Any?>("not-a-tile")
        lateinit var scroll: ScrollState
        runKitTest(size = DpSize(390.dp, 240.dp), content = {
            scroll = remember { ScrollState(0) }
            Box(Modifier.height(200.dp)) {
                EwmStickerGrid(
                    mine = emptyList(), builtIns = builtIns, applied = applied, labels = labels,
                    onApply = { applied = it }, onClear = {}, onImport = {}, scrollState = scroll,
                )
            }
        }) {
            waitForIdle()
            assertEquals(0, scroll.value)
            applied = "b15"
            waitForIdle()
            assertEquals(0, scroll.value, "a later choice scrolled the library")
        }
    }

    /** Item 7: with `selectOnFocus = false` arrows move focus only; Enter and Space choose. */
    @Test
    fun choiceChips_focusDoesNotSelect_enterAndSpaceDo() {
        val chosen = mutableListOf<Int>()
        runKitTest(theme = KitTheme.DarkPointer, content = {
            EwmChoiceChips(
                items = listOf(EwmChoiceChip(1, "One"), EwmChoiceChip(2, "Two"), EwmChoiceChip(3, "Three")),
                selected = 1,
                onSelect = { chosen += it },
                contentDescription = "Templates",
                itemTestTag = { "chip$it" },
                selectOnFocus = false,
            )
        }) {
            onNodeWithTag("chip1").requestFocus()
            onNodeWithTag("chip1").performKeyInput { pressKey(Key.DirectionRight) }
            waitForIdle()
            onNodeWithTag("chip2").assertIsFocused()
            assertTrue(chosen.isEmpty(), "an arrow chose: $chosen")
            onNodeWithTag("chip2").performKeyInput { pressKey(Key.Enter) }
            waitForIdle()
            assertEquals(listOf(2), chosen)
            onNodeWithTag("chip2").performKeyInput { pressKey(Key.DirectionRight) }
            onNodeWithTag("chip3").performKeyInput { pressKey(Key.Spacebar) }
            waitForIdle()
            assertEquals(listOf(2, 3), chosen)
        }
    }

    /** Item 4: a library header replaces title, actions and close in the dock's header row. */
    @Test
    fun dock_libraryHeaderReplacesTheWholeRow() {
        var header by mutableStateOf(false)
        runKitTest(size = DpSize(390.dp, 800.dp), motion = MotionPolicy.Off, content = {
            EwmDock(
                tabs = listOf(EwmToolTab(1, "One", EwmIcons.Adjust)),
                selected = 1,
                onSelect = {},
                panel = {},
                state = EwmDockState.Expanded,
                windowHeight = 800.dp,
                libraryTitle = "Stickers",
                libraryActions = { EwmText("action", Modifier.testTag("action")) },
                libraryClose = { EwmText("close", Modifier.testTag("close")) },
                libraryHeader = if (header) ({ EwmText("2 selected", Modifier.testTag("bar")) }) else null,
            )
        }) {
            onNodeWithText("Stickers").assertExists()
            onNodeWithTag("close").assertExists()
            header = true
            waitForIdle()
            onNodeWithTag("bar").assertExists()
            onNodeWithText("Stickers").assertDoesNotExist()
            onNodeWithTag("action").assertDoesNotExist()
            onNodeWithTag("close").assertDoesNotExist()
        }
    }

    /** Item 2: the TextFieldValue overload keeps the caller's selection (the caret after the text). */
    @Test
    fun textField_valueOverloadKeepsTheCaret() {
        var value by mutableStateOf(TextFieldValue("abc", TextRange(3)))
        runKitTest(content = {
            EwmTextField(value, { value = it }, "Text", Modifier.testTag("field"))
        }) {
            onNodeWithTag("field").performTextInput("d")
            waitForIdle()
            onNodeWithTag("field").assertTextEquals("abcd", includeEditableText = true)
            assertEquals(TextRange(4), value.selection)
        }
    }

    /** Item 8: the slider's label column is the kit's to tell (Slider page 64 Touch, 56 Pointer). */
    @Test
    fun slider_labelColumnIsPublic() {
        assertEquals(64.dp, EwmSliderDefaults.labelColumn(EwmDensity.Touch))
        assertEquals(56.dp, EwmSliderDefaults.labelColumn(EwmDensity.Pointer))
    }
}
