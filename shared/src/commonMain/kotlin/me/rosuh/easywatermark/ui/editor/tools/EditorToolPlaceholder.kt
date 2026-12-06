package me.rosuh.easywatermark.ui.editor.tools

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import me.rosuh.easywatermark.ui.kit.containers.EwmDockRow
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.theme.EwmTheme

// Phase 4-0 placeholders only: the tool workers' implementations stop using these, and the file is
// deleted once no placeholder is left.

/** A placeholder row: the tool's [name], plus optional text buttons that move the dock so the skeleton can be exercised. */
@Composable
internal fun EditorToolPlaceholderRow(name: String, vararg actions: Pair<String, () -> Unit>) {
    EwmDockRow {
        EwmText(name, Modifier.weight(1f), style = EwmTheme.type.label, color = EwmTheme.colors.ink2)
        actions.forEach { (label, onClick) ->
            EwmButton(label, onClick, variant = EwmButtonVariant.Text, size = EwmButtonSize.Sm, singleLine = true)
        }
    }
}

/** A placeholder list body: the list's [name] centred in the room the dock gives it. */
@Composable
internal fun EditorToolPlaceholderBody(name: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        EwmText(name, style = EwmTheme.type.label, color = EwmTheme.colors.ink2, textAlign = TextAlign.Center)
    }
}
