@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The Color panel inside the real phone shell (UI refresh 4B; EditorPhoneStyle "颜色", ColorPicker
 * `--dock`, ADR-0046-D6 with the lead's ruling on alpha): presets write the old swatch values, the
 * picker and the hex value write opaque custom colours, the custom well keeps the last one, a stored
 * colour with alpha is shown opaque and never rewritten until the user changes it.
 */
class ColorToolPanelUiTest {
    private val swatches = EditorTestTags.panelControl(EditorTool.Color, "swatches")
    private val picker = EditorTestTags.panelControl(EditorTool.Color, "picker")
    private val hex = EditorTestTags.panelControl(EditorTool.Color, "hex")

    private fun ComposeUiTest.openColor() {
        tagged(EditorTestTags.tool(EditorTool.Color)).performClick()
        waitForIdle()
    }

    private fun ComposeUiTest.typeHex(text: String) {
        val field = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(hex)), useUnmergedTree = true)
        field.performTextReplacement(text)
        field.performImeAction()
        waitForIdle()
    }

    private fun ComposeUiTest.hexText(): String {
        val field = onNode(hasSetTextAction() and hasAnyAncestor(hasTestTag(hex)), useUnmergedTree = true).fetchSemanticsNode()
        return field.config[SemanticsProperties.EditableText].text
    }

    @Test
    fun dockLayout_swatchesBesideTheField_hueAndHexBelow_stageDoesNotMove() = runFontColorShell { _ ->
        val stage = tagged("sharedComposeWatermarkPreview").getBoundsInRoot()
        openColor()
        assertEquals(stage, tagged("sharedComposeWatermarkPreview").getBoundsInRoot(), "the panel is as tall as the others")
        val s = tagged(swatches).getBoundsInRoot()
        val h = tagged(hex).getBoundsInRoot()
        val p = tagged(picker).getBoundsInRoot()
        assertTrue(s.right <= p.right && s.left == p.left, "swatches at the start of the picker")
        // The first chip stands on the picker's edge; its 48 target reaches 8 past it.
        assertEquals(p.left.value - 8f, tagged("colorSwatch-FFFFFFFF").getBoundsInRoot().left.value, 0.5f, "the first chip on the start edge")
        assertTrue(h.top >= s.bottom, "hex on the third row")
        assertTrue(h.right <= p.right)
        // Eight cells with the old tags; amber (the default) chosen.
        listOf("FFFFFFFF", "FF000000", "FFFFB800", "FFFF3535", "FFFF008A", "FF00D1FF", "FF1BFF3F").forEach { tagged("colorSwatch-$it").assertExists() }
        tagged("colorSwatch-custom").assertIsNotSelected()
        tagged("colorSwatch-FFFFB800").assertIsSelected()
        assertEquals("FFB800", hexText())
    }

    @Test
    fun presetsWriteTheOldValues() = runFontColorShell { shell ->
        openColor()
        tagged("colorSwatch-FFFF3535").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFFFF3535.toInt()), shell.changes.last())
        tagged("colorSwatch-FFFF3535").assertIsSelected()
        assertEquals("FF3535", hexText())
        // The chosen preset again writes nothing; the empty custom well has nothing to apply.
        val count = shell.changes.size
        tagged("colorSwatch-FFFF3535").performClick()
        tagged("colorSwatch-custom").performClick()
        waitForIdle()
        assertEquals(count, shell.changes.size)
    }

    @Test
    fun hexWritesAnOpaqueCustomColour_andTheWellKeepsItAcrossAPreset() = runFontColorShell { shell ->
        openColor()
        typeHex("3a7")
        assertEquals(WatermarkConfigChange.Color(0xFF33AA77.toInt()), shell.changes.last())
        tagged("colorSwatch-custom").assertIsSelected()
        assertEquals(listOf("Custom color #33AA77"), tagged("colorSwatch-custom").fetchSemanticsNode().config[SemanticsProperties.ContentDescription])
        tagged("colorSwatch-FFFFFFFF").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFFFFFFFF.toInt()), shell.changes.last())
        tagged("colorSwatch-custom").performClick()
        waitForIdle()
        assertEquals(WatermarkConfigChange.Color(0xFF33AA77.toInt()), shell.changes.last())
        // Not hex: restored, nothing written.
        val count = shell.changes.size
        typeHex("zz")
        assertEquals(count, shell.changes.size)
        assertEquals("33AA77", hexText())
    }

    @Test
    fun pickerWritesEveryChangeAsAnOpaqueColour() = runFontColorShell { shell ->
        openColor()
        val hue = onNode(hasContentDescription("Hue") and hasAnyAncestor(hasTestTag(picker)), useUnmergedTree = true)
        hue.performSemanticsAction(SemanticsActions.SetProgress) { it(200f) }
        waitForIdle()
        val written = (shell.changes.last() as WatermarkConfigChange.Color).color
        assertEquals(0xFF, (written ushr 24) and 0xFF, "opaque")
        assertTrue(written != 0xFFFFB800.toInt())
        tagged("colorSwatch-custom").assertIsSelected()
        val field = onNode(
            hasContentDescription("Saturation and brightness") and hasAnyAncestor(hasTestTag(picker)) and
                SemanticsMatcher.keyIsDefined(SemanticsProperties.StateDescription),
            useUnmergedTree = true,
        )
        val before = shell.changes.size
        val darker = field.fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Darker" }
        runOnIdle { darker.action() }
        waitForIdle()
        assertEquals(before + 1, shell.changes.size)
        assertEquals(0xFF, ((shell.changes.last() as WatermarkConfigChange.Color).color ushr 24) and 0xFF)
    }

    @Test
    fun aStoredColourWithAlphaIsShownOpaqueAndNotRewrittenUntilChanged() = runFontColorShell(
        shell = FontColorShell(WaterMark.default.copy(textColor = 0x80FFB800.toInt())),
    ) { shell ->
        openColor()
        tagged("colorSwatch-FFFFB800").assertIsSelected()
        assertEquals("FFB800", hexText())
        // Same RGB typed: not a change.
        typeHex("FFB800")
        assertTrue(shell.changes.isEmpty(), "untouched colours are not rewritten: ${shell.changes}")
        assertEquals(0x80FFB800.toInt(), shell.waterMark.textColor)
        tagged("colorSwatch-FFFFB800").performClick()
        waitForIdle()
        assertEquals(listOf<WatermarkConfigChange>(WatermarkConfigChange.Color(0xFFFFB800.toInt())), shell.changes)
    }

    @Test
    fun pointer_swatchesTakeTheFirstRowAboveThePicker() = runFontColorShell(theme = KitTheme.DarkPointer) { _ ->
        val stage = tagged("sharedComposeWatermarkPreview").getBoundsInRoot()
        openColor()
        assertEquals(stage, tagged("sharedComposeWatermarkPreview").getBoundsInRoot())
        assertTrue(tagged(swatches).getBoundsInRoot().bottom <= tagged(picker).getBoundsInRoot().top)
        tagged("colorSwatch-custom").assertExists()
    }
}
