package me.rosuh.easywatermark.uitest.kit.containers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmListRow
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowGroup
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowTrailing
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowValue
import me.rosuh.easywatermark.ui.kit.containers.EwmListSwitchRow
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmListRowUiTest {

    @Test
    fun row_clicks_hasRoleAndTarget_andRowHeight_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Box(Modifier.width(360.dp)) {
                EwmListRowGroup(title = "Info") {
                    EwmListRow(
                        "Version",
                        Modifier.testTag("row"),
                        icon = EwmIcons.Version,
                        value = EwmListRowValue.Number("3.1.0"),
                        trailing = EwmListRowTrailing.Chevron,
                        onClick = { clicks++ },
                    )
                }
            }
        }) { theme ->
            onNodeWithTag("row")
                .assertRole(Role.Button)
                .assertMinimumTarget(theme.density)
                .assertHeightIsEqualTo(if (theme.density == EwmDensity.Pointer) 36.dp else 48.dp)
                .assertClickFires { clicks }
        }
    }

    @Test
    fun disabledRow_ignoresClicks() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            EwmListRow("Rate", Modifier.testTag("row"), enabled = false, onClick = { clicks++ })
        }) { onNodeWithTag("row").assertClickIgnored { clicks } }
    }

    @Test
    fun displayRow_hasNoClickAction() = runKitTest(content = {
        EwmListRow("Licence", Modifier.testTag("row"), value = EwmListRowValue.Text("Apache-2.0"))
    }) {
        onNodeWithTag("row").assert(SemanticsMatcher.keyNotDefined(SemanticsActions.OnClick))
    }

    @Test
    fun switchRow_isOneSwitch_andKeepsTheRowHeight_inEveryTheme() {
        var on by mutableStateOf(false)
        runKitTestInEveryTheme(content = { theme ->
            Box(Modifier.width(360.dp)) {
                EwmListSwitchRow(
                    "Show watermark bounds",
                    checked = on,
                    onCheckedChange = { on = it },
                    // The switch's drawn size: 52 × 32 touch, 36 × 20 pointer.
                    switch = { Box(if (theme.density == EwmDensity.Pointer) Modifier.size(36.dp, 20.dp) else Modifier.size(52.dp, 32.dp)) },
                    modifier = Modifier.testTag("row"),
                )
            }
        }) { theme ->
            onNodeWithTag("row")
                .assertRole(Role.Switch)
                .assertIsOff()
                .assertHeightIsEqualTo(if (theme.density == EwmDensity.Pointer) 36.dp else 48.dp)
            onNodeWithText("Show watermark bounds").performClick()
            onNodeWithTag("row").assertIsOn()
            onNodeWithTag("row").performClick()
            onNodeWithTag("row").assertIsOff()
        }
    }

    @Test
    fun aLongTitle_pushesTheValueUnderIt() = runKitTest(content = {
        Box(Modifier.width(320.dp)) {
            Column {
                EwmListRow(
                    "A title long enough to need the whole width of the row",
                    value = EwmListRowValue.Number("3.1.0"),
                    trailing = EwmListRowTrailing.External,
                    onClick = {},
                )
            }
        }
    }) {
        val title = onNodeWithText("A title long enough to need the whole width of the row", useUnmergedTree = true).getBoundsInRoot()
        val value = onNodeWithText("3.1.0", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(value.top >= title.bottom, "value sits under the title")
    }

    @Test
    fun aShortTitle_keepsTheValueAtTheEnd() = runKitTest(content = {
        Box(Modifier.width(320.dp)) {
            EwmListRow("Version", value = EwmListRowValue.Number("3.1.0"), onClick = {})
        }
    }) {
        val title = onNodeWithText("Version", useUnmergedTree = true).getBoundsInRoot()
        val value = onNodeWithText("3.1.0", useUnmergedTree = true).getBoundsInRoot()
        assertTrue(value.left > title.right, "value at the end of the same line")
        assertTrue(value.top < title.bottom, "same line")
    }
}
