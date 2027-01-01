package me.rosuh.easywatermark.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.browse_image_files
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import org.jetbrains.compose.resources.stringResource

/** Android offers Files alongside its photo library. Other hosts keep their existing pickers. */
val LocalBrowseImageFiles = compositionLocalOf<((append: Boolean) -> Unit)?> { null }

@Composable
internal fun BrowseImageFilesButton(append: Boolean, enabled: Boolean = true) {
    val browse = LocalBrowseImageFiles.current ?: return
    EwmIconButton(
        EwmIcons.Folder,
        stringResource(Res.string.browse_image_files),
        { browse(append) },
        enabled = enabled,
    )
}
