package me.rosuh.easywatermark.ui.kit.containers

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import me.rosuh.easywatermark.ui.icons.EwmGlyph
import me.rosuh.easywatermark.ui.icons.EwmIcon
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.foundation.ewmFadeIn
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity

/**
 * What a list shows when it has nothing (design system v21, EmptyState): one sentence [text] that
 * names what is missing (`body` / pointer `body-sm`, `ink-2`, centred, wraps), an optional [icon]
 * (the list's own glyph at `icon-hero` 24: search, font, template-list) and at most one [action]
 * that adds it (`EwmButton(Secondary, Sm)`, or `Text, Sm` where the list header already has the
 * same +). Search with no results gets no action. Not for loading (Progress). A list that could not
 * load passes the failure glyph with `danger` as [iconTint] (unspecified: `ink-2`) and a retry [action].
 *
 * Centre it where the list would be; it does not fill the panel's height. It fades in over
 * `dur-quick` when it enters composition (the list became empty) and goes at once when the
 * caller removes it. [announce]: a polite live region reads it once (search with no results).
 */
@Composable
fun EwmEmptyState(
    text: String,
    modifier: Modifier = Modifier,
    icon: EwmGlyph? = null,
    iconTint: Color = Color.Unspecified,
    announce: Boolean = false,
    action: (@Composable () -> Unit)? = null,
) {
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val space = EwmTheme.space
    val ink2 = EwmTheme.colors.ink2
    val visible = remember { MutableTransitionState(false) }
    visible.targetState = true
    AnimatedVisibility(visible, modifier, enter = ewmFadeIn(), exit = ExitTransition.None, label = "EwmEmptyState") {
        Column(
            Modifier.padding(
                horizontal = if (pointer) space.space12 else space.space16,
                vertical = if (pointer) space.space16 else space.space24,
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(space.space8),
        ) {
            if (icon != null) EwmIcon(icon, EwmTheme.size.iconHero, contentDescription = null, tint = iconTint.takeOrElse { ink2 })
            EwmText(
                text,
                if (announce) Modifier.semantics { liveRegion = LiveRegionMode.Polite } else Modifier,
                // Balanced lines: centred text does not leave one word alone under the rest.
                style = (if (pointer) EwmTheme.type.bodySm else EwmTheme.type.body).copy(lineBreak = LineBreak.Heading),
                color = ink2,
                textAlign = TextAlign.Center,
            )
            if (action != null) {
                // The action sits space-8 further down than the gap between the other parts.
                Box(Modifier.padding(top = space.space8)) { action() }
            }
        }
    }
}
