package me.rosuh.easywatermark.uitest.kit.overlays

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmMinimumTarget
import me.rosuh.easywatermark.ui.theme.EwmTheme

/** Stand-in for the inputs group's buttons in overlay slots: a tagged clickable with a label. */
@Composable
internal fun TestButton(label: String, tag: String = label, enabled: Boolean = true, onClick: () -> Unit = {}) {
    Box(
        Modifier
            .testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .ewmMinimumTarget()
            .background(EwmTheme.colors.field)
            .padding(horizontal = EwmTheme.space.space16, vertical = EwmTheme.space.space8),
        contentAlignment = Alignment.Center,
    ) { EwmText(label, style = EwmTheme.type.action) }
}
