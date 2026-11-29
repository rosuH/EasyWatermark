package me.rosuh.easywatermark.ui.kit.foundation

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.takeOrElse
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import me.rosuh.easywatermark.ui.theme.EwmTheme

/**
 * The colour of text and icons inside the nearest kit container: a container sets it for its
 * content (`CompositionLocalProvider(LocalEwmContentColor provides colors.onAccent)`), and
 * [EwmText] and [me.rosuh.easywatermark.ui.icons.EwmIcon] read it by default. Kit components never
 * read Material's `LocalContentColor`. Unspecified outside any container: read it through
 * [currentEwmContentColor], which falls back to `ink`.
 */
val LocalEwmContentColor = compositionLocalOf { Color.Unspecified }

/** [LocalEwmContentColor], or `ink` of the current colour set when no container has set one. */
@Composable
@ReadOnlyComposable
fun currentEwmContentColor(): Color = LocalEwmContentColor.current.takeOrElse { EwmTheme.colors.ink }

/**
 * The kit's text primitive, over [BasicText]. [style] is a type token (`EwmTheme.type.label`);
 * [color] defaults to the container's content colour. Font sizes are sp, so text follows the
 * system font scale (guide 10): give it room to wrap rather than a fixed height.
 *
 * [autoSize]: the kit's one way to fit a one-line label into a fixed share (a segment, a tool tab):
 * `TextAutoSize.StepBased(minFontSize = …, maxFontSize = style.fontSize, stepSize = …)` with
 * `maxLines = 1, softWrap = false`. Only labels the page lets shrink use it; text never ellipsizes
 * unless the page says so.
 */
@Composable
fun EwmText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = EwmTheme.type.body,
    color: Color = currentEwmContentColor(),
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    autoSize: TextAutoSize? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merged(color, textAlign),
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        autoSize = autoSize,
    )
}

/** [EwmText] for styled runs (a highlighted search match, a font previewed in its own family). */
@Composable
fun EwmText(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    style: TextStyle = EwmTheme.type.body,
    color: Color = currentEwmContentColor(),
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
    minLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Clip,
    softWrap: Boolean = true,
    autoSize: TextAutoSize? = null,
    onTextLayout: ((TextLayoutResult) -> Unit)? = null,
) {
    BasicText(
        text = text,
        modifier = modifier,
        style = style.merged(color, textAlign),
        onTextLayout = onTextLayout,
        overflow = overflow,
        softWrap = softWrap,
        maxLines = maxLines,
        minLines = minLines,
        autoSize = autoSize,
    )
}

private fun TextStyle.merged(color: Color, textAlign: TextAlign?): TextStyle =
    merge(TextStyle(color = color, textAlign = textAlign ?: TextAlign.Unspecified))
