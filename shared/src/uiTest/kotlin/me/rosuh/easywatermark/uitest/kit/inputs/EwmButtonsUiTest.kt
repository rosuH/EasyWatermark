package me.rosuh.easywatermark.uitest.kit.inputs

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import kotlin.test.Test
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.assertClickFires
import me.rosuh.easywatermark.uitest.kit.assertClickIgnored
import me.rosuh.easywatermark.uitest.kit.assertMinimumTarget
import me.rosuh.easywatermark.uitest.kit.assertRole
import me.rosuh.easywatermark.uitest.kit.runKitTestInEveryTheme

@OptIn(ExperimentalTestApi::class)
class EwmButtonsUiTest {

    @Test
    fun button_everyVariantAndTier_rendersInEveryTheme() {
        runKitTestInEveryTheme(motion = MotionPolicy.Off, content = {
            Column {
                EwmButtonVariant.entries.forEach { variant ->
                    EwmButtonSize.entries.forEach { size ->
                        EwmButton("${variant.name}-${size.name}", {}, variant = variant, size = size, icon = EwmIcons.Export)
                    }
                }
                EwmButton("expanded", {}, expanded = true)
                EwmButton("loading", {}, loading = true)
                EwmButton("disabled", {}, enabled = false)
            }
        }) {
            onNodeWithText("Primary-Lg").assertRole(Role.Button)
            onNodeWithText("TextAccent-Sm").assertRole(Role.Button)
        }
    }

    @Test
    fun button_clickRoleAndTarget_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            EwmButton("导出", { clicks++ }, Modifier.testTag("b"), variant = EwmButtonVariant.Primary, size = EwmButtonSize.Sm)
        }) { theme ->
            onNodeWithTag("b").assertRole(Role.Button).assertMinimumTarget(theme.density).assertClickFires { clicks }
        }
    }

    @Test
    fun button_heightFollowsTierAndDensity() {
        runKitTestInEveryTheme(content = {
            EwmButton("导出", {}, Modifier.testTag("b"), size = EwmButtonSize.Lg)
        }) { theme ->
            val expected = if (theme.density == EwmDensity.Pointer) EwmTheme.size.controlLgPointer else EwmTheme.size.controlTouch
            onNodeWithTag("b").assertHeightIsAtLeast(expected)
        }
    }

    @Test
    fun button_disabledAndLoading_ignoreClicks() {
        var clicks = 0
        runKitTestInEveryTheme(motion = MotionPolicy.Off, content = {
            Column {
                EwmButton("disabled", { clicks++ }, Modifier.testTag("d"), enabled = false)
                EwmButton("loading", { clicks++ }, Modifier.testTag("l"), loading = true)
            }
        }) {
            onNodeWithTag("d").assertClickIgnored { clicks }
            onNodeWithTag("l").assertClickIgnored { clicks }
        }
    }

    @Test
    fun iconButton_clickRoleLabelAndTarget_inEveryTheme() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Column {
                EwmIconButtonVariant.entries.forEach { variant ->
                    EwmIconButton(EwmIcons.Back, variant.name, {}, variant = variant)
                }
                EwmIconButton(EwmIcons.Edit, "small", { clicks++ }, Modifier.testTag("s"), size = EwmIconButtonSize.Small)
            }
        }) { theme ->
            onNodeWithTag("s")
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ContentDescription, listOf("small")))
                .assertRole(Role.Button)
                .assertMinimumTarget(theme.density)
                .assertClickFires { clicks }
        }
    }

    @Test
    fun iconButton_toggle_flipsAndExposesSwitch() {
        runKitTestInEveryTheme(content = {
            var on by remember { mutableStateOf(false) }
            EwmIconButton(EwmIcons.TemplateList, "模板列表", { on = !on }, Modifier.testTag("t"), checked = on)
        }) {
            onNodeWithTag("t").assertRole(Role.Switch).assertIsOff().performClick().assertIsOn()
        }
    }

    @Test
    fun iconButton_toggleOn_readsOn_andDisabledIgnores() {
        var clicks = 0
        runKitTestInEveryTheme(content = {
            Column {
                EwmIconButton(EwmIcons.TemplateList, "on", {}, Modifier.testTag("on"), checked = true)
                EwmIconButton(EwmIcons.Delete, "off", { clicks++ }, Modifier.testTag("x"), enabled = false)
            }
        }) {
            onNodeWithTag("on").assertIsOn()
                .assert(SemanticsMatcher.expectValue(SemanticsProperties.ToggleableState, ToggleableState.On))
            onNodeWithTag("x").assertClickIgnored { clicks }
        }
    }
}
