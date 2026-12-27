package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.kit.inputs.EwmCheckbox
import me.rosuh.easywatermark.ui.kit.inputs.EwmSearchField
import me.rosuh.easywatermark.ui.kit.inputs.EwmSelectionMark
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextField
import me.rosuh.easywatermark.ui.kit.inputs.EwmTextFieldDisplay
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTheme
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTest
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmFieldsAndTogglesUiTest {

    @Test
    fun textField_typingReportsEveryChange_inEveryTheme() {
        runKitTestInEveryTheme(content = {
            var text by remember { mutableStateOf("") }
            Column(Modifier.width(EwmTheme.size.inspectorM)) {
                EwmTextField(text, { text = it }, "水印文字", Modifier.testTag("tf"), placeholder = "水印文字")
                EwmTextField("x", {}, "单行", singleLine = true)
                EwmTextField("", {}, "禁用", Modifier.testTag("off"), enabled = false)
                EwmTextFieldDisplay("第一行\n第二行", {}, "水印文字")
            }
        }) {
            onNodeWithTag("tf").performClick()
            onNodeWithTag("tf").performTextInput("图片")
            onNodeWithTag("tf").assertTextEquals("图片")
            onNodeWithTag("off").assertIsNotEnabled()
        }
    }

    @Test
    fun textFieldDisplay_clickOpensTyping_targetHolds() {
        var opens = 0
        runKitTestInEveryTheme(content = {
            EwmTextFieldDisplay("第一行\n第二行", { opens++ }, "水印文字", Modifier.testTag("d").width(EwmTheme.size.inspectorS))
        }) { theme ->
            onNodeWithTag("d").assertRole(Role.Button).assertMinimumTarget(theme.density).assertClickFires { opens }
        }
    }

    /** It opens the typing state, so it answers the finger as the buttons beside it do. */
    @Test
    fun textFieldDisplay_heldTouch_showsThePressedGround() = runKitTest(KitTheme.DarkTouch, motion = MotionPolicy.Off, content = {
        EwmTextFieldDisplay("a", {}, "水印文字", Modifier.testTag("d").width(EwmTheme.size.inspectorS))
    }) {
        // The field's own ground, clear of the text at its start.
        fun ground() = onNodeWithTag("d").captureToImage().toPixelMap().let { it[it.width / 2, it.height / 2] }
        waitForIdle()
        assertEquals(KitTheme.DarkTouch.colors.field, ground())
        onNodeWithTag("d").performTouchInput { down(center) }
        waitForIdle()
        assertEquals(KitTheme.DarkTouch.colors.pressed, ground())
        onNodeWithTag("d").performTouchInput { up() }
        waitForIdle()
        assertEquals(KitTheme.DarkTouch.colors.field, ground())
    }

    @Test
    fun searchField_clearAppearsWithText_andClears_andEscClears() = runKitTest(content = {
        var query by remember { mutableStateOf("") }
        EwmSearchField(
            query, { query = it }, "搜索字体", "清除字体搜索",
            Modifier.testTag("search").width(EwmTheme.size.inspectorS),
            clearTestTag = "clear",
        )
    }) {
        onNodeWithTag("clear").assertDoesNotExist()
        onNodeWithTag("search").performClick()
        onNodeWithTag("search").performTextInput("Noto")
        onNodeWithTag("clear").assertRole(Role.Button).performClick()
        onNodeWithTag("search").assertTextEquals("")
        onNodeWithTag("clear").assertDoesNotExist()
        onNodeWithTag("search").performTextInput("Geist")
        onNodeWithTag("search").requestFocus()
        onNodeWithTag("search").performKeyInput { pressKey(Key.Escape) }
        onNodeWithTag("search").assertTextEquals("")
    }

    @Test
    fun switch_togglesRoleAndTarget_inEveryTheme() {
        runKitTestInEveryTheme(content = {
            var on by remember { mutableStateOf(false) }
            Column {
                EwmSwitch(on, { on = it }, Modifier.testTag("s"))
                EwmSwitch(true, null)
            }
        }) { theme ->
            onNodeWithTag("s").assertRole(Role.Switch).assertMinimumTarget(theme.density).assertIsOff()
                .performClick().assertIsOn()
        }
    }

    @Test
    fun switch_disabled_ignoresClicks() {
        var changes = 0
        runKitTestInEveryTheme(content = {
            EwmSwitch(true, { changes++ }, Modifier.testTag("s"), enabled = false)
        }) {
            onNodeWithTag("s").assertClickIgnored { changes }
        }
    }

    @Test
    fun checkbox_threeStates_roleTargetClick_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = { theme ->
            // The hit area hangs over the layout (the page's `::after`): keep the boxes a target apart.
            Column(verticalArrangement = Arrangement.spacedBy(theme.density.target)) {
                EwmCheckbox(ToggleableState.Indeterminate, { clicks++ }, Modifier.testTag("all"))
                EwmCheckbox(ToggleableState.On, {}, Modifier.testTag("on"))
                EwmCheckbox(ToggleableState.Off, {}, Modifier.testTag("off"), enabled = false)
                EwmSelectionMark(true)
                EwmSelectionMark(false)
            }
        }) { theme ->
            onNodeWithTag("all")
                .assertRole(Role.Checkbox)
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.Indeterminate))
                .assertMinimumTarget(theme.density)
                .assertClickFires { clicks }
            onNodeWithTag("on").assertIsOn()
            onNodeWithTag("off").assertClickIgnored { clicks }
        }
    }

    @Test
    fun checkbox_inARow_drawsOnly() = runKitTest(content = {
        EwmCheckbox(ToggleableState.On, null, Modifier.testTag("c"))
    }) {
        // No toggleable of its own: the row holds the semantics.
        val config = onNodeWithTag("c").fetchSemanticsNode().config
        assertEquals(false, config.contains(SemanticsProperties.ToggleableState))
    }
}
