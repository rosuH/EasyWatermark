package me.rosuh.easywatermark.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.copy
import me.rosuh.easywatermark.shared.generated.resources.recovery_crash_info
import me.rosuh.easywatermark.shared.generated.resources.recovery_jump_to_store
import me.rosuh.easywatermark.shared.generated.resources.recovery_mode_tips
import me.rosuh.easywatermark.shared.generated.resources.recovery_mode_tips_send
import me.rosuh.easywatermark.shared.generated.resources.recovery_send_email
import me.rosuh.easywatermark.shared.generated.resources.recovery_send_telegram
import me.rosuh.easywatermark.shared.generated.resources.recovery_send_title
import me.rosuh.easywatermark.shared.generated.resources.recovery_title
import me.rosuh.easywatermark.shared.generated.resources.turn_off_recovery_mode
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.containers.EwmListRow
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowGroup
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowTrailing
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBar
import me.rosuh.easywatermark.ui.kit.containers.EwmTopBarVariant
import me.rosuh.easywatermark.ui.kit.foundation.EwmText
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastHost
import me.rosuh.easywatermark.ui.kit.overlays.EwmToastState
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import org.jetbrains.compose.resources.stringResource

/**
 * Android crash-recovery page (ADR-0016; design system v21, Recovery): what happened and what to
 * do, the details exactly as they would be sent, copy, three ways to send them (each leaves the
 * app), and the way back at the bottom. No primary button: sending helps, closing goes back to the
 * app, both the user's choice. Always the dark set, whatever the system setting (amends
 * ADR-0042-D3).
 *
 * [crashInfo] is the whole text that leaves the device (version, system and model, time, then the
 * stack); the host builds it. [toasts]: the page's toast host (copy results, no mail app, no
 * store), shown above the bottom button.
 */
@Composable
fun RecoveryScreen(
    crashInfo: String,
    onCopy: () -> Unit,
    onSendEmail: () -> Unit,
    onTelegram: () -> Unit,
    onStore: () -> Unit,
    onCloseRecovery: () -> Unit,
    modifier: Modifier = Modifier,
    toasts: EwmToastState? = null,
) {
    EwmScreenTheme(EwmColorMode.Dark) {
        val colors = EwmTheme.colors
        val space = EwmTheme.space
        Column(
            modifier = modifier
                .fillMaxSize()
                .background(colors.surface)
                .ewmTestTagsAsResourceId()
                .testTag("sharedComposeRecoveryScreen")
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            // The page is where the app starts this time: a title and no way back.
            EwmTopBar(EwmTopBarVariant.Page, title = stringResource(Res.string.recovery_title))
            Box(Modifier.weight(1f).fillMaxWidth()) {
                RecoveryBody(crashInfo, onCopy, onSendEmail, onTelegram, onStore)
                if (toasts != null) {
                    EwmToastHost(toasts, Modifier.align(Alignment.BottomCenter).padding(bottom = space.space16))
                }
            }
            // The way out, in the thumb zone: full width inside the gutters, at most dock-max.
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(start = space.space16, end = space.space16, top = space.space8, bottom = space.space16),
                contentAlignment = Alignment.Center,
            ) {
                EwmButton(
                    stringResource(Res.string.turn_off_recovery_mode),
                    onCloseRecovery,
                    Modifier.widthIn(max = EwmTheme.size.dockMax).testTag("sharedComposeRecoveryClose"),
                    variant = EwmButtonVariant.Secondary,
                    size = EwmButtonSize.Lg,
                    fill = true,
                )
            }
        }
    }
}

@Composable
private fun RecoveryBody(
    crashInfo: String,
    onCopy: () -> Unit,
    onSendEmail: () -> Unit,
    onTelegram: () -> Unit,
    onStore: () -> Unit,
) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val padTop = space.space8
    val padBottom = space.space24
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The page scrolls only when even the details' minimum height does not fit (large text).
        val viewport = maxHeight - padTop - padBottom
        Box(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = space.space8, end = space.space8, top = padTop, bottom = padBottom),
            contentAlignment = Alignment.TopCenter,
        ) {
            FillColumn(
                fill = viewport,
                minLog = space.space48 * 4,
                modifier = Modifier.widthIn(max = EwmTheme.size.pageMax).fillMaxWidth(),
                lead = {
                    Column(
                        Modifier
                            .widthIn(max = EwmTheme.size.proseMax)
                            .padding(start = space.space8, end = space.space8, bottom = space.space16),
                        verticalArrangement = Arrangement.spacedBy(space.space8),
                    ) {
                        EwmText(stringResource(Res.string.recovery_mode_tips), style = EwmTheme.type.body, color = colors.ink)
                        EwmText(stringResource(Res.string.recovery_mode_tips_send), style = EwmTheme.type.body, color = colors.ink2)
                    }
                },
                log = { CrashLog(crashInfo) },
                rest = {
                    Column {
                        Row(Modifier.padding(start = space.space8, end = space.space8, top = space.space12, bottom = space.space8)) {
                            EwmButton(
                                stringResource(Res.string.copy),
                                onCopy,
                                variant = EwmButtonVariant.Secondary,
                                size = EwmButtonSize.Sm,
                                icon = EwmIcons.Copy,
                            )
                        }
                        EwmListRowGroup(title = stringResource(Res.string.recovery_send_title)) {
                            EwmListRow(
                                stringResource(Res.string.recovery_send_email),
                                trailing = EwmListRowTrailing.External,
                                onClick = onSendEmail,
                            )
                            EwmListRow(
                                stringResource(Res.string.recovery_send_telegram),
                                trailing = EwmListRowTrailing.External,
                                onClick = onTelegram,
                            )
                            EwmListRow(
                                stringResource(Res.string.recovery_jump_to_store),
                                trailing = EwmListRowTrailing.External,
                                onClick = onStore,
                            )
                        }
                    }
                },
            )
        }
    }
}

/**
 * The details block: exactly what would be sent, `caption` `ink-2` on `field`, scrolling both ways
 * in place (lines are not wrapped), selectable, and one focusable stop named for screen readers.
 */
@Composable
private fun CrashLog(crashInfo: String, modifier: Modifier = Modifier) {
    val colors = EwmTheme.colors
    val space = EwmTheme.space
    val shape = RoundedCornerShape(EwmTheme.radius.radiusLg)
    val label = stringResource(Res.string.recovery_crash_info)
    Box(
        modifier
            .padding(horizontal = space.space8)
            .fillMaxSize()
            .clip(shape)
            .background(colors.field, shape)
            .semantics { contentDescription = label }
            .focusable()
            .verticalScroll(rememberScrollState())
            .horizontalScroll(rememberScrollState()),
    ) {
        SelectionContainer {
            EwmText(
                crashInfo,
                Modifier.padding(horizontal = space.space16, vertical = space.space12),
                style = EwmTheme.type.caption,
                color = colors.ink2,
                softWrap = false,
            )
        }
    }
}

/**
 * [lead], [log], [rest] stacked; the log takes what the others leave of [fill], at least [minLog]
 * (the Recovery page's "信息框保持至少 192 高"); the column is then taller than [fill] and the
 * enclosing scroll takes over.
 */
@Composable
private fun FillColumn(
    fill: Dp,
    minLog: Dp,
    modifier: Modifier,
    lead: @Composable () -> Unit,
    log: @Composable () -> Unit,
    rest: @Composable () -> Unit,
) {
    Layout(content = { lead(); log(); rest() }, modifier = modifier) { measurables, constraints ->
        val (leadM, logM, restM) = measurables
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val leadP = leadM.measure(loose)
        val restP = restM.measure(loose)
        val logH = maxOf(minLog.roundToPx(), fill.roundToPx() - leadP.height - restP.height)
        val logP = logM.measure(Constraints.fixed(constraints.maxWidth, logH))
        val width = constraints.maxWidth
        layout(width, leadP.height + logH + restP.height) {
            leadP.placeRelative(0, 0)
            logP.placeRelative(0, leadP.height)
            restP.placeRelative(0, leadP.height + logH)
        }
    }
}
