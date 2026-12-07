package me.rosuh.easywatermark.ui.about

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarDefaults
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.foundation.EwmEdge
import me.rosuh.easywatermark.ui.kit.foundation.ewmHairline
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.LocalEwmDensity
import me.rosuh.easywatermark.ui.usesLargeScreenDialog

/**
 * The page frame shared by About and Open source licences (design system v21, About,
 * AboutDesktop, Licenses; `79-page`): `surface` from edge to edge, the TopBar (back + title), then
 * one scrolling column at most `page-max` wide and centred. The column has `space-8` of inline
 * padding and rows bring another `space-8`, so icons and titles land on the 16 gutter under the
 * back arrow. Body padding `space-8` / `space-24` on touch, `space-24` / `space-48` on pointer.
 *
 * On pointer the bar reads as the Desktop toolbar: `surface` with the one `line` below it.
 * [topBarStartInset] is the room the window keeps at the bar's start (macOS traffic lights);
 * [topBarTopInset] lowers the bar so its row meets the lights' (macOS: their 52 pt row's middle).
 *
 * [backArmed] false leaves the back on screen but inert and out of the accessibility tree (About
 * while its exit plays or while Open source licences covers it), so exactly one back is ever live.
 *
 * The root takes every pointer that reaches it: a page opened over another (Licences over About)
 * must not let a tap through its gaps.
 *
 * [alwaysBounce] keeps the column draggable when its content fits: the column is never shorter
 * than the viewport plus one pixel, so the scroll always has range. Compose hands a drag to the
 * overscroll effect only while the state can scroll, so without that range a short page (About on
 * most phones, the licences page everywhere) neither moves nor bounces. On by platform
 * ([aboutPageAlwaysBounces]): iOS, where pages rubber-band like a `UIScrollView` that always
 * bounces; Android and Desktop keep their own rule (stretch only when the content scrolls).
 */
@Composable
internal fun AboutPageFrame(
    title: String,
    onBack: () -> Unit,
    backTestTag: String,
    columnTestTag: (large: Boolean) -> String,
    modifier: Modifier = Modifier,
    backArmed: Boolean = true,
    topBarStartInset: Dp = 0.dp,
    topBarTopInset: Dp = 0.dp,
    alwaysBounce: Boolean = aboutPageAlwaysBounces,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val pointer = LocalEwmDensity.current == EwmDensity.Pointer
    val insets = WindowInsets.safeDrawing
    Column(
        modifier
            .fillMaxSize()
            .background(colors.surface)
            .pointerInput(Unit) {},
    ) {
        EwmTopBar(
            variant = EwmTopBarVariant.Page,
            modifier = Modifier
                .then(if (pointer) Modifier.ewmHairline(EwmEdge.Bottom, colors.line) else Modifier)
                .windowInsetsPadding(insets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(top = topBarTopInset),
            title = title,
            startInset = topBarStartInset,
            navigation = {
                EwmTopBarDefaults.BackButton(
                    onClick = { if (backArmed) onBack() },
                    // Disarmed: the tag stays (tests find it), the button's name and action go.
                    modifier = Modifier
                        .testTag(backTestTag)
                        .then(if (backArmed) Modifier else Modifier.clearAndSetSemantics {}),
                )
            },
        )
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val large = usesLargeScreenDialog(editorLayoutClass(maxWidth.value, maxHeight.value))
            val bounceMinHeight = maxHeight + with(LocalDensity.current) { 1.toDp() }
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .then(if (alwaysBounce) Modifier.heightIn(min = bounceMinHeight) else Modifier)
                    .windowInsetsPadding(insets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                    .padding(horizontal = space.space8)
                    .padding(
                        top = if (pointer) space.space24 else space.space8,
                        bottom = if (pointer) space.space48 else space.space24,
                    ),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(
                    Modifier
                        .widthIn(max = EwmTheme.size.pageMax)
                        .fillMaxWidth()
                        .testTag(columnTestTag(large)),
                    verticalArrangement = Arrangement.spacedBy(space.space16),
                    content = content,
                )
            }
        }
    }
}

/** Whether [AboutPageFrame] drags and bounces when its content fits: iOS only. */
internal expect val aboutPageAlwaysBounces: Boolean
