package me.rosuh.easywatermark.perf

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.ui.DraftRenderConflator
import me.rosuh.easywatermark.ui.cachedOverlayCell
import me.rosuh.easywatermark.ui.renderOverlayCell

/**
 * `AndroidEditorScreen` of this checkout between a control and the Session, and between the Session and
 * the preview, without its UI: text mode, one photo of [imageWidth] px that is decoded already.
 * [SessionAbPerfTest] is the same file in both checkouts of an A/B; this one differs.
 *
 * Main thread only. [onCell] gets the config whose cell the preview would now draw.
 */
internal class SessionAbEditor(
    context: Context,
    private val session: WatermarkSessionViewModel,
    scope: CoroutineScope,
    private val imageWidth: Int,
    private val onCell: (WaterMark) -> Unit,
) {
    private val fontAccess = AndroidWatermarkFontAccess.shared(context)
    private val env = AndroidCommonRaster.textRasterEnv(context)
    private var paintToken = 0
    private var paintedToken = 0

    private val paints = DraftRenderConflator<Pair<Int, WaterMark>>(scope) { (token, wm) ->
        if (token != paintToken) return@DraftRenderConflator
        val family = withContext(Dispatchers.Default) { (fontAccess.resolve(wm.fontRef) as FontResolution.Success).family }
        renderOverlayCell(wm, imageWidth, 0.5f, 0.5f, env, null, family)
        // Published also when a newer edit is waiting.
        if (token > paintedToken) {
            paintedToken = token
            onCell(wm)
        }
    }

    fun onConfigChange(change: WatermarkConfigChange) = session.applyConfig(change)

    fun onWaterMark(wm: WaterMark) {
        val family = fontAccess.resolved(wm.fontRef)?.family
        if (family != null && cachedOverlayCell(wm, imageWidth, 0.5f, 0.5f, env, null, family) != null) {
            paintedToken = paintToken
            onCell(wm)
        }
        paintToken += 1
        paints.submit(paintToken to wm)
    }

    fun close() = paints.close()

    companion object {
        const val CHECKOUT = "new"

        fun clearCells() = CommonWatermarkPipeline.clearCellMemo()

        /** Null where a batch always runs one photo after the other. */
        fun maxParallelExports(port: ExportPipelinePort, images: List<ImageInfo>): Int? = port.maxParallelExports(images)
    }
}
