package me.rosuh.easywatermark.uitest.kit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import io.github.takahirom.roborazzi.captureRoboImage
import kotlin.test.Test
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.theme.MotionPolicy

/**
 * Roborazzi golden for a fixed kit scene on Desktop (desktopTest only).
 * Record with `:shared:recordRoborazziDesktop`, check with `:shared:verifyRoborazziDesktop`.
 * Goldens: `shared/src/desktopTest/roborazzi/` (recorded on macOS). Lives in desktopTest (not
 * uiTest) because uiTest is also merged into the iOS test source sets, which have no Roborazzi
 * dependency. The product screens' goldens are [me.rosuh.easywatermark.uitest.ProductGoldenUiTest].
 */
@OptIn(ExperimentalTestApi::class)
class KitGoldenUiTest {

    @Test
    fun kitButtonsAndSwitch_lightTouch() = runKitTest(
        theme = KitTheme.LightTouch,
        size = DpSize(240.dp, 200.dp),
        motion = MotionPolicy.Off,
        content = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                EwmButton(text = "Export", onClick = {}, variant = EwmButtonVariant.Primary, size = EwmButtonSize.Lg)
                EwmButton(text = "Cancel", onClick = {}, variant = EwmButtonVariant.Secondary)
                EwmSwitch(checked = true, onCheckedChange = {})
            }
        },
    ) {
        waitForIdle()
        onRoot().captureRoboImage()
    }
}
