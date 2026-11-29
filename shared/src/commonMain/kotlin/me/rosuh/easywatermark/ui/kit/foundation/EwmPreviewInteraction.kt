package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.interaction.HoverInteraction
import androidx.compose.foundation.interaction.Interaction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow

/** An interaction state shown statically in the catalog (the spec previews' `.is-hover`, `.is-pressed`, `.is-focus`). */
enum class EwmPreviewState { Hovered, Pressed, Focused }

/**
 * Catalog only: an interaction source that reports [states] to every collector from the start,
 * so a component pass it as its `interactionSource` and draws hovered / pressed / focused without
 * a pointer. Its focus ring shows whatever the input mode (the catalog is clicked with a mouse).
 * Real input on the component still flows through.
 */
@Composable
fun rememberEwmPreviewInteractionSource(vararg states: EwmPreviewState): MutableInteractionSource {
    val key = states.toSet()
    return remember(key) { EwmPreviewInteractionSource(key) }
}

internal class EwmPreviewInteractionSource(
    states: Set<EwmPreviewState>,
    private val live: MutableInteractionSource = MutableInteractionSource(),
) : MutableInteractionSource by live {
    private val preset: List<Interaction> = states.map {
        when (it) {
            EwmPreviewState.Hovered -> HoverInteraction.Enter()
            EwmPreviewState.Pressed -> PressInteraction.Press(Offset.Zero)
            EwmPreviewState.Focused -> FocusInteraction.Focus()
        }
    }

    override val interactions: Flow<Interaction> = flow {
        preset.forEach { emit(it) }
        emitAll(live.interactions)
    }
}
