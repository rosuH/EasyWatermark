package me.rosuh.easywatermark.render

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkMode

/**
 * Android edge for ADR-0018 common 光栅: [TextRasterEnv] bootstrap + [Bitmap] ↔ [ImageBitmap].
 * Export calls [composeForExport]. Editor main preview uses [composeCell] (ADR-0033).
 */
object AndroidCommonRaster {

    @Volatile
    private var memoEnv: Pair<Context, TextRasterEnv>? = null

    fun textRasterEnv(context: Context): TextRasterEnv {
        val app = context.applicationContext
        val memo = memoEnv
        if (memo != null && memo.first === app) return memo.second
        // One resolver: the warm-up, the preview and an export may all be the first to ask.
        return synchronized(this) {
            memoEnv?.takeIf { it.first === app }?.second ?: TextRasterEnv(
                fontFamilyResolver = createFontFamilyResolver(app),
                density = Density(1f),
                layoutDirection = LayoutDirection.Ltr,
            ).also { memoEnv = app to it }
        }
    }

    /**
     * Compose [config] over [background]. Optional [icon] for Image mode.
     * [composeOverBackground] only reads the source and allocates its own output — no copy.
     * Off-main only — call from IO/Default, never Compose Main.
     */
    fun composeToBitmap(
        context: Context,
        background: Bitmap,
        config: WaterMark,
        imageInfo: ImageInfo,
        icon: Bitmap? = null,
        fontFamily: FontFamily? = null,
    ): Bitmap {
        PreviewSourceReuseProbe.beginCompose()
        return try {
            val env = textRasterEnv(context)
            val iconIb = icon?.asImageBitmap()
            if (config.markMode == WatermarkMode.Image) {
                require(iconIb != null) { "AndroidCommonRaster: Image mode requires icon bitmap" }
            }
            PreviewSourceReuseProbe.recordCompose()
            val composed = CommonWatermarkPipeline.compose(
                background = background.asImageBitmap(),
                config = config,
                env = env,
                icon = iconIb,
                offsetX = imageInfo.offsetX,
                offsetY = imageInfo.offsetY,
                fontFamily = fontFamily,
            )
            composed.asAndroidBitmap()
        } finally {
            PreviewSourceReuseProbe.endCompose()
        }
    }

    /**
     * [composeToBitmap] for an export that owns [source]: the watermark goes into [source] itself, and
     * only a bitmap that cannot take it (wide gamut) gets a new sRGB frame. [source]'s photo pixels are
     * gone afterwards, so never pass a cached bitmap.
     */
    fun composeForExport(
        context: Context,
        source: Bitmap,
        config: WaterMark,
        imageInfo: ImageInfo,
        icon: Bitmap? = null,
        fontFamily: FontFamily? = null,
    ): Bitmap {
        val target = source.asImageBitmap()
        if (!CommonWatermarkPipeline.canComposeInto(target)) {
            // An opaque photo stays opaque under a watermark, but a new frame does not know it.
            return composeToBitmap(context, source, config, imageInfo, icon, fontFamily)
                .apply { setHasAlpha(source.hasAlpha()) }
        }
        // An Ultra HDR photo brings its gain map along, and a JPEG encode would write it back: HDR
        // screens would light the watermark up with the brightness of the photo under it. Android 15
        // drops it when a Canvas is made on the bitmap, Android 14 does not.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) source.gainmap = null
        PreviewSourceReuseProbe.beginCompose()
        try {
            PreviewSourceReuseProbe.recordCompose()
            CommonWatermarkPipeline.composeInto(
                target = target,
                config = config,
                env = textRasterEnv(context),
                icon = icon?.asImageBitmap(),
                offsetX = imageInfo.offsetX,
                offsetY = imageInfo.offsetY,
                fontFamily = fontFamily,
            )
        } finally {
            PreviewSourceReuseProbe.endCompose()
        }
        return source
    }

    /**
     * Overlay cell raster + logical dimensions (ADR-0033). Off-main. Export still bakes.
     */
    fun composeCellRaster(
        context: Context,
        config: WaterMark,
        imageWidth: Int,
        icon: Bitmap? = null,
        fontFamily: FontFamily? = null,
    ): RasteredWatermarkCell {
        val env = textRasterEnv(context)
        val iconIb = icon?.asImageBitmap()
        if (config.markMode == WatermarkMode.Image) {
            require(iconIb != null) { "AndroidCommonRaster.composeCellRaster: Image mode requires icon bitmap" }
        }
        PreviewSourceReuseProbe.recordCompose()
        return CommonWatermarkPipeline.composeCellRaster(
            imageWidth = imageWidth.coerceAtLeast(1),
            config = config,
            env = env,
            icon = iconIb,
            fontFamily = fontFamily,
        )
    }

    /**
     * Overlay cell only (ADR-0033). Off-main. Export still bakes.
     */
    fun composeCell(
        context: Context,
        config: WaterMark,
        imageWidth: Int,
        icon: Bitmap? = null,
        fontFamily: FontFamily? = null,
    ): androidx.compose.ui.graphics.ImageBitmap =
        composeCellRaster(context, config, imageWidth, icon, fontFamily).bitmap

    /**
 * Image-space cell width/height for CLAMP hit-testing under common preview.
 * Off-main only.
     */
    fun cellSizePx(
        context: Context,
        config: WaterMark,
        imageInfo: ImageInfo,
        icon: Bitmap? = null,
    ): Pair<Int, Int> {
        val env = textRasterEnv(context)
        val cell = when (config.markMode) {
            WatermarkMode.Text -> CommonWatermarkPipeline.composeTextCellRaster(
                imageWidth = imageInfo.width.coerceAtLeast(1),
                config = config,
                env = env,
            )
            WatermarkMode.Image -> {
                val iconIb = icon?.asImageBitmap()
                    ?: error("AndroidCommonRaster.cellSizePx: Image mode requires icon bitmap")
                CommonWatermarkPipeline.composeIconCellRaster(config, iconIb)
            }
        }
        return cell.logicalWidth to cell.logicalHeight
    }
}
