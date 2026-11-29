package me.rosuh.easywatermark.ui.about

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.about_title_open_source
import me.rosuh.easywatermark.ui.kit.containers.EwmListRow
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowGroup
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowTrailing
import me.rosuh.easywatermark.ui.kit.containers.EwmListRowValue
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import org.jetbrains.compose.resources.stringResource

/** One shipped third-party library: [name] and [license] are proper names, never translated. */
@Immutable
data class OssLibrary(val name: String, val license: String, val url: String)

/**
 * What the app ships that needs crediting (Licenses page), sorted by name. Geist Mono is the UI
 * number face (SIL OFL 1.1 asks to list it; full text in `THIRD_PARTY_NOTICES.md`). Phosphor Icons
 * stays while the old drawables still ship (phase 7 removes both).
 */
val EwmOpenSourceLibraries: List<OssLibrary> = listOf(
    OssLibrary("Coil", "Apache 2.0", "https://github.com/coil-kt/coil"),
    OssLibrary("Geist Mono", "SIL OFL 1.1", "https://github.com/vercel/geist-font"),
    OssLibrary(
        "Material Components for Android",
        "Apache 2.0",
        "https://github.com/material-components/material-components-android",
    ),
    OssLibrary("Phosphor Icons", "MIT", "https://github.com/phosphor-icons/core"),
).sortedBy { it.name.lowercase() }

/**
 * Open source licences (design system v21, Licenses): the page TopBar over one group of rows, a
 * library per row, its name and its licence, `external` at the end; a tap opens the library's page
 * through [onOpenLink]. When name and licence do not fit on one line the licence drops under the
 * name (ListRow). Follows the system light / dark setting (ADR-0042-D3).
 */
@Composable
fun OpenSourceScreen(
    onBack: () -> Unit,
    onOpenLink: (String) -> Unit,
    modifier: Modifier = Modifier,
    libraries: List<OssLibrary> = EwmOpenSourceLibraries,
    topBarStartInset: Dp = 0.dp,
) {
    EwmScreenTheme(EwmColorMode.FollowSystem) {
        AboutPageFrame(
            title = stringResource(Res.string.about_title_open_source),
            onBack = onBack,
            backTestTag = "openSourceBack",
            columnTestTag = { "openSourceContentMaxWidth" },
            modifier = modifier,
            topBarStartInset = topBarStartInset,
        ) {
            EwmListRowGroup {
                libraries.forEach { library ->
                    EwmListRow(
                        title = library.name,
                        value = EwmListRowValue.Text(library.license),
                        trailing = EwmListRowTrailing.External,
                        onClick = { onOpenLink(library.url) },
                    )
                }
            }
        }
    }
}
