package me.rosuh.easywatermark.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.ui.launch.LaunchMarkAccess
import me.rosuh.easywatermark.utils.bitmap.decodeSampledBitmapFromResourceSync

/**
 * Launch's way to the saved watermark's font and sticker (ADR-0045-D3b): the editor preview's
 * own access — [AndroidWatermarkFontAccess] and the same sampled decode at the icon long edge.
 */
@Composable
internal fun rememberAndroidLaunchMarkAccess(): LaunchMarkAccess {
    val context = LocalContext.current.applicationContext
    return remember(context) { androidLaunchMarkAccess(context) }
}

private fun androidLaunchMarkAccess(context: Context): LaunchMarkAccess = LaunchMarkAccess(
    fonts = AndroidWatermarkFontAccess.shared(context),
    sticker = { wm ->
        withContext(Dispatchers.IO) {
            decodeSampledBitmapFromResourceSync(
                context.contentResolver,
                Uri.parse(wm.iconUri.value),
                WatermarkIconCache.ICON_MAX_EDGE_PX,
                WatermarkIconCache.ICON_MAX_EDGE_PX,
            ).data?.bitmap?.asImageBitmap()
        }
    },
)
