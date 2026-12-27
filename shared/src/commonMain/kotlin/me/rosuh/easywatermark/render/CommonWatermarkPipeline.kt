package me.rosuh.easywatermark.render

import androidx.compose.runtime.State
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.unit.sp
import me.rosuh.easywatermark.data.model.TextPaintStyle
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import kotlin.concurrent.Volatile
import kotlin.experimental.ExperimentalObjCRefinement
import kotlin.native.HiddenFromObjC

/**
 * Pure commonMain paint path for preview and export.
 *
 * Platforms supply decoded background (and optional icon), [TextRasterEnv], and [WaterMark].
 * Optionally supply a platform-prepared [FontFamily] for Text mode; omitted/`null` preserves the
 * default resolver path (Android production compatibility). Image mode ignores [fontFamily].
 * Encode / MediaStore / Photos / path I/O stay platform-side — this object never accepts or returns
 * paths, encoded bytes, or platform-native image handles.
 *
 * [WatermarkCellComposer] remains a public primitive while Desktop/iOS production still call it
 * directly (residuals owned by C2/C3; native Android oracle by C4). C1 only deepens this pipeline API.
 *
 * Cells are memoised: equal inputs return the same frozen [RasteredWatermarkCell] to preview and
 * export. Alpha, tile mode and offsets apply at draw time and are not part of the key. Callers must
 * not draw into, recycle or close a returned cell.
 *
 * What [compose] and [composeInto] make for one photo and the memo does not keep is freed before they
 * return or throw. A returned cell never is: a preview draws it for as long as it likes.
 */
@OptIn(ExperimentalObjCRefinement::class)
object CommonWatermarkPipeline {

    /**
     * An icon above this many bytes (512 × 512) is not memoised: the key would keep a full-size
     * export icon alive. Editor icons are decoded at [WatermarkIconCache.ICON_MAX_EDGE_PX].
     */
    private const val MAX_MEMO_ICON_BYTES: Long = 1024L * 1024

    /** Reading a larger cell ([MarkInk]) would cost the UI thread milliseconds of a frame. */
    private const val MAX_UI_THREAD_INK_PX: Long = 256L * 256

    private val cellMemo = WatermarkCellMemo()
    private val iconRasterLock = IconCacheLock()

    /**
     * Everything that decides a text cell's pixels. [resolvedFont] is what [fontFamily] loads to right
     * now: a family compares equal by name or identity while an async load or a replaced font changes
     * the face behind it. [locales] picks the glyph variants of Han text.
     */
    private data class TextCellKey(
        val text: String,
        val fontPx: Float,
        val color: Int,
        val textStyle: TextPaintStyle,
        val typeface: TextTypeface,
        val fontFamily: FontFamily?,
        val resolvedFont: Any,
        val degree: Float,
        val hGap: Int,
        val vGap: Int,
        val env: TextRasterEnv,
        val locales: LocaleList,
    )

    private data class IconCellKey(
        val icon: IconPixels,
        val scale: Float,
        val degree: Float,
        val hGap: Int,
        val vGap: Int,
    )

    private class IconPixels(icon: ImageBitmap) {
        private val source = icon.pixelSource()
        private val generation = icon.pixelGeneration()

        override fun equals(other: Any?): Boolean =
            other is IconPixels && source === other.source && generation == other.generation

        override fun hashCode(): Int = generation
    }

    /**
     * What the newest text raster asked the resolver for, and got. A resolver cannot be asked without
     * loading the font, so this is how [cachedCellRaster] knows the face.
     */
    private class DrawnFont(
        private val resolver: FontFamily.Resolver,
        private val family: FontFamily?,
        private val weight: FontWeight,
        private val style: FontStyle,
        val face: State<Any>,
    ) {
        fun answers(resolver: FontFamily.Resolver, family: FontFamily?, weight: FontWeight, style: FontStyle) =
            this.resolver === resolver && this.family == family && this.weight == weight && this.style == style
    }

    @Volatile
    private var drawnFont: DrawnFont? = null

    /** Drops every memoised cell and tile (memory pressure). Cells already handed out stay valid. */
    @HiddenFromObjC
    fun clearCellMemo() {
        cellMemo.clear()
    }

    /**
     * Compose [config] over [background] using shared cell + [WatermarkCellComposer.composeOverBackground].
     *
     * @param icon required when [WaterMark.markMode] is [WatermarkMode.Image]; ignored for Text mode.
     * @param fontFamily optional prepared family for Text mode only; omitted/`null` = current default.
     */
    fun compose(
        background: ImageBitmap,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap? = null,
        fontFamily: FontFamily? = null,
    ): ImageBitmap {
        return compose(
            background = background,
            config = config,
            env = env,
            icon = icon,
            offsetX = 0.5f,
            offsetY = 0.5f,
            fontFamily = fontFamily,
        )
    }

    /**
     * Same as [compose] but applies fractional [offsetX]/[offsetY] for CLAMP/decal placement
     * (image-space 0..1, matching Android [ImageInfo.offsetX]/[offsetY]).
     *
     * @param fontFamily optional prepared family for Text mode only; omitted/`null` = current default.
     *   Forwarded only into [composeTextCell]; Image mode ignores it completely.
     */
    fun compose(
        background: ImageBitmap,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap?,
        offsetX: Float,
        offsetY: Float,
        fontFamily: FontFamily? = null,
    ): ImageBitmap {
        return WatermarkCellComposer.onCopyOf(background) { out ->
            drawWatermark(out, config, env, icon, offsetX, offsetY, fontFamily)
        }
    }

    /**
     * Whether [composeInto] accepts [target]: alive, mutable (not [freezeForDraw]-ed), 8888 and sRGB.
     * Otherwise use [compose], which converts into a new bitmap.
     */
    @HiddenFromObjC
    fun canComposeInto(target: ImageBitmap): Boolean = target.isInPlaceTarget()

    /**
     * [compose] without the second full frame: draws the watermark onto [target], the decoded photo
     * itself. The result has the pixels [compose] would return for [target] as its background.
     *
     * [target] must satisfy [canComposeInto] and must be the caller's own: its photo pixels are gone
     * afterwards, so never pass a frame that a preview, cache or retry still uses.
     *
     * @throws IllegalArgumentException if [target] cannot be drawn into, before anything is drawn.
     */
    @HiddenFromObjC
    fun composeInto(
        target: ImageBitmap,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap? = null,
        offsetX: Float = 0.5f,
        offsetY: Float = 0.5f,
        fontFamily: FontFamily? = null,
    ) {
        require(canComposeInto(target)) {
            "CommonWatermarkPipeline.composeInto needs a live, mutable, sRGB 8888 target"
        }
        drawWatermark(target, config, env, icon, offsetX, offsetY, fontFamily)
    }

    private fun drawWatermark(
        target: ImageBitmap,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap?,
        offsetX: Float,
        offsetY: Float,
        fontFamily: FontFamily?,
    ) {
        val repeat = config.drawnTileMode() == WatermarkTileMode.REPEAT
        WatermarkCellComposer.composeOnto(
            target = target,
            cell = cellRaster(target.width, config, env, icon, fontFamily),
            tileMode = config.drawnTileMode(),
            offsetX = if (repeat) config.repeatOffsetX else offsetX,
            offsetY = if (repeat) config.repeatOffsetY else offsetY,
            alpha = (config.alpha.coerceIn(0, 255)) / 255f,
            // With gaps this wide at least half of the cell is transparent.
            sparse = (100L + config.hGap.coerceAtLeast(0)) * (100L + config.vGap.coerceAtLeast(0)) >= 20_000L,
            ownsCell = config.markMode == WatermarkMode.Image && icon != null && !icon.isMemoised(),
        )
    }

    private fun WaterMark.drawnTileMode(): WatermarkTileMode = when (tileMode) {
        WatermarkTileMode.CLAMP -> WatermarkTileMode.CLAMP
        else -> WatermarkTileMode.REPEAT
    }

    private fun cellRaster(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap?,
        fontFamily: FontFamily?,
    ): RasteredWatermarkCell = when (config.markMode) {
        WatermarkMode.Text -> composeTextCellRaster(imageWidth, config, env, fontFamily)
        WatermarkMode.Image -> {
            require(icon != null && icon.width > 0 && icon.height > 0) {
                "CommonWatermarkPipeline: Image mode requires a decoded non-empty icon"
            }
            composeIconCellRaster(imageWidth, config, icon)
        }
    }

    /**
     * Raster one text cell for [config] with capped backing bitmap and un-capped logical dims.
     *
     * @param fontFamily when non-null, set on the cell [TextStyle]; when null, leave family unset so
     *   the env's default resolver path is used (preserves the pre-C1 default resolver path).
     */
    fun composeTextCellRaster(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        fontFamily: FontFamily? = null,
    ): RasteredWatermarkCell {
        val (weight, fontStyle) = config.textTypeface.toComposeFontStyle()
        // The lookup sits inside the lock too: a second caller with the same key waits for the first
        // raster and then finds it, and a Skiko font load never races a paragraph build.
        return withComposeTextCellLock {
            val face = env.fontFamilyResolver.resolve(fontFamily, weight, fontStyle)
            drawnFont = DrawnFont(env.fontFamilyResolver, fontFamily, weight, fontStyle, face)
            val key = textCellKey(imageWidth, config, env, fontFamily, face.value)
            cellMemo.get(key) ?: WatermarkCellComposer.composeTextCellRaster(
                env = env,
                content = WatermarkTextContent(
                    text = key.text,
                    style = TextStyle(
                        fontFamily = fontFamily,
                        fontWeight = weight,
                        fontStyle = fontStyle,
                        fontSize = key.fontPx.sp,
                        drawStyle = config.textStyle.toComposeDrawStyle(),
                    ),
                    color = Color(config.textColor),
                ),
                degree = config.degree,
                hGapPercent = config.hGap,
                vGapPercent = config.vGap,
            ).also { cellMemo.put(key, it) }
        }
    }

    private fun textCellKey(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        fontFamily: FontFamily?,
        resolvedFont: Any,
    ): TextCellKey {
        val safeTextSize = if (config.textSize.isFinite()) {
            config.textSize.coerceIn(WatermarkConfigRules.MIN_TEXT_SIZE, 1_000f)
        } else {
            WatermarkConfigRules.DEFAULT_TEXT_SIZE
        }
        return TextCellKey(
            text = config.text.ifEmpty { " " },
            fontPx = WatermarkGeometry.fontPx(safeTextSize, imageWidth.coerceAtLeast(1)).coerceAtLeast(0.5f),
            color = config.textColor,
            textStyle = config.textStyle,
            typeface = config.textTypeface,
            fontFamily = fontFamily,
            resolvedFont = resolvedFont,
            degree = config.degree,
            hGap = config.hGap,
            vGap = config.vGap,
            env = env,
            locales = LocaleList.current,
        )
    }

    private fun iconScale(imageWidth: Int, config: WaterMark, icon: ImageBitmap) =
        WatermarkGeometry.iconScale(config.textSize, imageWidth, icon.width, icon.height)

    private fun iconCellKey(imageWidth: Int, config: WaterMark, icon: ImageBitmap) =
        IconCellKey(IconPixels(icon), iconScale(imageWidth, config, icon), config.degree, config.hGap, config.vGap)

    /**
     * Raster one text cell for [config].
     *
     * @param fontFamily when non-null, set on the cell [TextStyle]; when null, leave family unset so
     *   the env's default resolver path is used (preserves the pre-C1 default resolver path).
     */
    fun composeTextCell(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        fontFamily: FontFamily? = null,
    ): ImageBitmap = composeTextCellRaster(imageWidth, config, env, fontFamily).bitmap

    /** Raster one sticker cell for a photo [imageWidth] px wide ([WatermarkGeometry.iconScale]). */
    fun composeIconCellRaster(imageWidth: Int, config: WaterMark, icon: ImageBitmap): RasteredWatermarkCell {
        if (!icon.isMemoised()) return rasterIconCell(imageWidth, config, icon)
        return iconRasterLock.withLock {
            val key = iconCellKey(imageWidth, config, icon)
            cellMemo.get(key) ?: rasterIconCell(imageWidth, config, icon).also { cellMemo.put(key, it, icon.byteSize()) }
        }
    }

    /** Whether a cell of this icon goes into the memo; otherwise every raster is a new bitmap. */
    private fun ImageBitmap.isMemoised(): Boolean = byteSize() <= MAX_MEMO_ICON_BYTES

    private fun rasterIconCell(imageWidth: Int, config: WaterMark, icon: ImageBitmap): RasteredWatermarkCell =
        WatermarkCellComposer.composeIconCellRaster(
            icon = icon,
            degree = config.degree,
            hGapPercent = config.hGap,
            vGapPercent = config.vGap,
            scaleRatio = iconScale(imageWidth, config, icon),
            alpha = 1f, // alpha applied once at composition (iOS rule)
        ).let { it.copy(spots = iconSpots(iconInk(icon), it.contentWidth, it.contentHeight, config.degree)) }

    fun composeIconCell(imageWidth: Int, config: WaterMark, icon: ImageBitmap): ImageBitmap =
        composeIconCellRaster(imageWidth, config, icon).bitmap

    /**
     * One overlay cell raster + logical dims for the live editor preview (not a baked photo).
     * Hosts call it off the UI thread, so a small REPEAT cell also gets its stitched tile here.
     */
    fun composeCellRaster(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap? = null,
        fontFamily: FontFamily? = null,
    ): RasteredWatermarkCell = cellRaster(imageWidth, config, env, icon, fontFamily).also { cell ->
        if (config.alpha > 0 && config.drawnTileMode() == WatermarkTileMode.REPEAT && cell.isExactPitch()) {
            // A tile that is not kept could not be found again.
            repeatTileFor(cell.bitmap, onUnkept = { it.releasePixels() })
        }
        // A mark near the edge needs it to be placed, and that happens on the UI thread.
        if (!isReadyToPlace(cell, config)) cell.spots?.inkOf(cell.bitmap)
    }

    /** False for a large Single cell whose pixels are not read yet, as after a switch from Repeat. */
    internal fun isReadyToPlace(cell: RasteredWatermarkCell, config: WaterMark): Boolean =
        config.drawnTileMode() != WatermarkTileMode.CLAMP || cell.spots?.hasInk != false ||
            cell.bitmap.width.toLong() * cell.bitmap.height <= MAX_UI_THREAD_INK_PX

    /**
     * The cell [composeCellRaster] would return for the same inputs if it is finished and memoised,
     * else null. For the UI thread: it never rasters, never loads a font and never waits for a raster
     * in progress. Text is found only in the font of the newest text raster.
     */
    @HiddenFromObjC
    fun cachedCellRaster(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap? = null,
        fontFamily: FontFamily? = null,
    ): RasteredWatermarkCell? = when (config.markMode) {
        WatermarkMode.Text -> {
            val (weight, fontStyle) = config.textTypeface.toComposeFontStyle()
            drawnFont?.takeIf { it.answers(env.fontFamilyResolver, fontFamily, weight, fontStyle) }
                ?.let { cellMemo.get(textCellKey(imageWidth, config, env, fontFamily, it.face.value)) }
        }
        WatermarkMode.Image ->
            icon?.takeUnless { it.isReleased() }?.let { cellMemo.get(iconCellKey(imageWidth, config, it)) }
    }

    /**
     * The stitched tile kept with [cell], building it if needed; null when [cell] is not small.
     *
     * [onUnkept] gets the tile when the memo does not hold [cell]. Then only this caller has the tile
     * and may release it; a kept one may be on screen or in another export.
     */
    internal fun repeatTileFor(cell: ImageBitmap, onUnkept: (ImageBitmap) -> Unit = {}): ImageBitmap? {
        cellMemo.repeatTile(cell)?.let { return it }
        val tile = stitchRepeatTile(cell) ?: return null
        val kept = cellMemo.putRepeatTile(cell, tile)
        if (kept == null) onUnkept(tile) else if (kept !== tile) tile.releasePixels()
        return kept ?: tile
    }

    /** The visible part of [cell], kept with it; null when nothing is visible. [onUnkept]: see [repeatTileFor]. */
    internal fun inkFor(cell: ImageBitmap, onUnkept: (ImageBitmap) -> Unit): CellInk? {
        cellMemo.ink(cell)?.let { return it }
        val ink = cropToInk(cell) ?: return null
        val kept = cellMemo.putInk(cell, ink)
        if (kept == null) onUnkept(ink.bitmap) else if (kept !== ink) ink.bitmap.releasePixels()
        return kept ?: ink
    }

    /** [repeatTileFor] without building: cheap enough for the UI thread. */
    internal fun repeatTileOrNull(cell: ImageBitmap): ImageBitmap? = cellMemo.repeatTile(cell)

    /** One overlay cell for the live editor preview (not a baked photo). */
    fun composeCell(
        imageWidth: Int,
        config: WaterMark,
        env: TextRasterEnv,
        icon: ImageBitmap? = null,
        fontFamily: FontFamily? = null,
    ): ImageBitmap = composeCellRaster(imageWidth, config, env, icon, fontFamily).bitmap
}
