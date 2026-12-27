@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.kit.content

import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.content.EwmExportBatchStatus
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.kit.content.EwmExportList
import me.rosuh.easywatermark.ui.kit.content.EwmExportListItem
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstrip
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripAddCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCell
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripCounter
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripExportMark
import me.rosuh.easywatermark.ui.kit.content.EwmFilmstripStatus
import me.rosuh.easywatermark.ui.kit.content.EwmFontRow
import me.rosuh.easywatermark.ui.kit.content.EwmFontRowTrigger
import me.rosuh.easywatermark.ui.kit.content.EwmStageFoot
import me.rosuh.easywatermark.ui.kit.content.EwmStageRemoveTarget
import me.rosuh.easywatermark.ui.kit.content.EwmStageTools
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRow
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowDefaults
import me.rosuh.easywatermark.ui.kit.content.EwmTemplateRowEditor
import me.rosuh.easywatermark.ui.kit.content.ewmCropMarks
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

class KitContentListsUiTest {

    // region TemplateRow

    @Test
    fun templateRow_everyTheme_appliesOnClick_withTarget() {
        var applied = 0
        runKitTestInEveryTheme(content = {
            Column {
                EwmTemplateRow("仅限本次投递", { applied++ }, Modifier.width(320.dp).testTag("row"))
                EwmTemplateRowEditor(field = { EwmText("field") }, actions = { EwmText("Done") })
            }
        }) { theme ->
            onNodeWithContentDescription("仅限本次投递").assertIsDisplayed()
            onNode(hasClickRole(Role.Button)).assertMinimumTarget(theme.density).assertClickFires { applied }
            onNodeWithText("Done").assertIsDisplayed()
        }
    }

    @Test
    fun templateRow_disabled_ignoresClicks() {
        var applied = 0
        runKitTest(content = { EwmTemplateRow("text", { applied++ }, Modifier.width(320.dp), enabled = false) }) {
            onNode(hasClickRole(Role.Button)).assertClickIgnored { applied }
        }
    }

    @Test
    fun templateRow_accessibleNameIsTheFullTextNotTheCutOne() {
        val full = "line one\nline two\nline three"
        runKitTest(content = { EwmTemplateRow(full, {}, Modifier.width(320.dp)) }) {
            onNode(hasClickRole(Role.Button))
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf(full)))
            // The drawn, shortened copy is not read a second time.
            onAllNodes(androidx.compose.ui.test.hasText("\u2026", substring = true), useUnmergedTree = true).assertCountEquals(0)
        }
    }

    @Test
    fun templateRow_everyTheme_theTwoActionTargetsNeverOverlap() = runKitTestInEveryTheme(content = {
        EwmTemplateRow("text", {}, Modifier.width(320.dp), actions = {
            EwmTemplateRowDefaults.EditButton("Edit", {}, Modifier.testTag("edit"))
            EwmTemplateRowDefaults.DeleteButton("Delete", {}, Modifier.testTag("delete"))
        })
    }) { theme ->
        val edit = onNodeWithTag("edit").assertMinimumTarget(theme.density).getBoundsInRoot()
        val delete = onNodeWithTag("delete").assertMinimumTarget(theme.density).getBoundsInRoot()
        assertEquals(delete.left.value, edit.right.value, 0.5f, "$theme: side by side, no overlap")
    }

    // endregion

    // region FontRow

    @Test
    fun fontRow_everyTheme_states() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Column(Modifier.width(320.dp)) {
                EwmFontRow("Selected", "sample", { clicks++ }, selected = true)
                EwmFontRow("Loading", "sample", { clicks++ }, loading = true)
                EwmFontRow("Gone", "sample", { clicks++ }, available = false)
                EwmFontRowTrigger("Serif", { clicks++ }, "Choose watermark font: Serif", expanded = true)
            }
        }) { theme ->
            onNode(hasText("Selected")).assertRole(Role.RadioButton).assertIsSelected().assertMinimumTarget(theme.density)
                .assert(hasStateDescription("Selected"))
            onNode(hasText("Loading")).assert(hasStateDescription("Loading font…")).assertClickFires { clicks }
            onNode(hasText("Gone")).assert(hasStateDescription("Unavailable")).assertClickIgnored { clicks }
            onNodeWithContentDescription("Choose watermark font: Serif").assertRole(Role.Button).assertClickFires { clicks }
        }
    }

    private fun hasText(text: String) = androidx.compose.ui.test.hasText(text).and(SemanticsMatcher.keyIsDefined(SemanticsProperties.Role))

    // endregion

    // region Filmstrip

    @Test
    fun filmstripCell_everyTheme_states() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Row {
                EwmFilmstripCell(true, { clicks++ }, "Photo 1 of 4", thumbnail = { Box(Modifier.size(10.dp)) })
                EwmFilmstripCell(false, { clicks++ }, "Photo 2 of 4", status = EwmFilmstripStatus.Pending)
                EwmFilmstripCell(false, { clicks++ }, "Photo 3 of 4", status = EwmFilmstripStatus.Failed)
                EwmFilmstripCell(false, { clicks++ }, "Photo 4 of 4", exportMark = EwmFilmstripExportMark.Done, orientation = Orientation.Vertical)
                EwmFilmstripAddCell({ clicks++ })
            }
        }) { theme ->
            onNodeWithContentDescription("Photo 1 of 4").assertRole(Role.RadioButton).assertIsSelected().assertMinimumTarget(theme.density)
            onNodeWithContentDescription("Photo 2 of 4").assert(hasStateDescription("Preparing")).assertClickIgnored { clicks }
            onNodeWithContentDescription("Photo 3 of 4").assertRole(Role.Button).assert(hasStateDescription("Import failed")).assertClickFires { clicks }
            onNodeWithContentDescription("Photo 4 of 4").assert(hasStateDescription("Exported"))
            onNodeWithContentDescription("Add images").assertMinimumTarget(theme.density).assertClickFires { clicks }
        }
    }

    /** A screen reader offers custom actions only on the element it reads out: the one with the name. */
    @Test
    fun filmstripCell_customActionsSitOnTheNamedNode() {
        val remove = CustomAccessibilityAction("Remove") { true }
        runKitTest(content = {
            Row {
                EwmFilmstripStatus.entries.forEach { EwmFilmstripCell(false, {}, "Photo $it", status = it, customActions = listOf(remove)) }
            }
        }) {
            EwmFilmstripStatus.entries.forEach {
                onNodeWithContentDescription("Photo $it")
                    .assert(SemanticsMatcher.expectValue(SemanticsActions.CustomActions, listOf(remove)))
            }
        }
    }

    @Test
    fun filmstrip_arrowsSkipPending_deleteRemoves() {
        val statuses = listOf(EwmFilmstripStatus.Ready, EwmFilmstripStatus.Pending, EwmFilmstripStatus.Ready)
        var removed = -1
        runKitTest(KitTheme.DarkPointer, content = {
            var current by remember { mutableIntStateOf(0) }
            EwmFilmstrip(
                count = 3,
                selected = current,
                onSelect = { current = it },
                modifier = Modifier.width(400.dp),
                isSelectable = { statuses[it] == EwmFilmstripStatus.Ready },
                onDelete = { removed = it },
            ) { index, cellModifier ->
                EwmFilmstripCell(index == current, { current = index }, "Photo ${index + 1}", cellModifier, status = statuses[index])
            }
        }) {
            onNodeWithContentDescription("Photo 1").requestFocus()
            onNodeWithContentDescription("Photo 1").performKeyInput { pressKey(Key.DirectionRight) }
            onNodeWithContentDescription("Photo 3").assertIsSelected()
            onNodeWithContentDescription("Photo 3").performKeyInput { pressKey(Key.Delete) }
            assertEquals(2, removed)
        }
    }

    @Test
    fun filmstrip_endFocusesALastCellOutsideTheViewport_onceTheHostScrollsThere() {
        val count = 12
        var removed = -1
        runKitTest(KitTheme.DarkPointer, content = {
            var current by remember { mutableIntStateOf(0) }
            val state = rememberLazyListState()
            // The host scrolls to the current photo (EditorPhotoStrip's job).
            LaunchedEffect(current) { state.scrollToItem(current) }
            EwmFilmstrip(
                count = count,
                selected = current,
                onSelect = { current = it },
                modifier = Modifier.width(200.dp),
                state = state,
                onDelete = { removed = it },
            ) { index, cellModifier ->
                EwmFilmstripCell(index == current, { current = index }, "Photo ${index + 1}", cellModifier)
            }
        }) {
            onNodeWithContentDescription("Photo 1").requestFocus()
            onNodeWithContentDescription("Photo 1").performKeyInput { pressKey(Key.MoveEnd) }
            waitForIdle()
            onNodeWithContentDescription("Photo $count").assertIsSelected().assertIsFocused()
            onNode(isFocused()).performKeyInput { pressKey(Key.Delete) }
            assertEquals(count - 1, removed)
        }
    }

    @Test
    fun filmstripCounter_readsAsOneGroup() = runKitTest(content = {
        EwmFilmstripCounter(2, 3, { EwmText("<") }, { EwmText(">") }, "Photo 2 of 3")
    }) {
        onNodeWithContentDescription("Photo 2 of 3").assertIsDisplayed()
        onNodeWithText("2\u00A0/\u00A03", useUnmergedTree = true).assertDoesNotExist()
    }

    // endregion

    // region ExportList and Stage parts

    @Test
    fun exportList_everyTheme_rowsReadNameSizeAndState() = runKitTestInEveryTheme(content = {
        EwmExportList("Exported 1 / 3 (1 failed)", Modifier.width(360.dp), status = EwmExportBatchStatus.Failed, retry = { EwmText("Retry failed") }) {
            EwmExportListItem("fuji", ".jpg", 1600, 1067, EwmExportItemState.Done)
            EwmExportListItem("tower", ".jpg", 1067, 1600, EwmExportItemState.Busy)
            EwmExportListItem("card", ".png", 640, 480, EwmExportItemState.Failed, failureText = "Storage problem.")
            EwmExportListItem("wait", ".png", 10, 10, EwmExportItemState.Waiting)
            // A size not known yet (0): no size line, never a placeholder.
            EwmExportListItem("unsized", ".heic", 0, 0, EwmExportItemState.Idle)
        }
    }) {
        onNodeWithText("Exported 1 / 3 (1 failed)").assertIsDisplayed()
        onNodeWithText("Retry failed").assertIsDisplayed()
        onNode(hasContentDescription("fuji.jpg, 1600\u00A0×\u00A01067, Exported")).assertIsDisplayed()
        onNode(hasContentDescription("tower.jpg, 1067\u00A0×\u00A01600, Exporting")).assertIsDisplayed()
        onNode(hasContentDescription("card.png, Storage problem., Export failed")).assertIsDisplayed()
        onNode(hasContentDescription("wait.png, 10\u00A0×\u00A010, Waiting to export")).assertIsDisplayed()
        onNode(hasContentDescription("unsized.heic")).assertIsDisplayed()
        onNodeWithText("0\u00A0×\u00A00").assertDoesNotExist()
    }

    @Test
    fun stageParts_everyTheme_render_offToolIsNotPlaced() = runKitTestInEveryTheme(content = {
        Column {
            Box(Modifier.size(120.dp, 80.dp).ewmCropMarks().testTag("photo"))
            EwmStageFoot(
                tools = {
                    EwmStageTools(
                        showReset = false,
                        showDone = true,
                        reset = { EwmText("reset", Modifier.testTag("reset")) },
                        done = { EwmText("done", Modifier.testTag("done")) },
                    )
                },
                hint = { EwmText("Low resolution") },
            )
            EwmStageFoot(dragging = true, remove = { EwmStageRemoveTarget("Drag here to remove", over = true) })
        }
    }) {
        onNodeWithTag("photo").assertIsDisplayed()
        onNodeWithTag("done").assertIsDisplayed()
        onNodeWithTag("reset").assertDoesNotExist()
        onNodeWithText("Low resolution").assertIsDisplayed()
        // The remove target is a drag target only: hidden from screen readers.
        onNodeWithText("Drag here to remove").assertDoesNotExist()
    }

    // endregion

    private fun hasClickRole(role: Role) = SemanticsMatcher.expectValue(SemanticsProperties.Role, role)
}
