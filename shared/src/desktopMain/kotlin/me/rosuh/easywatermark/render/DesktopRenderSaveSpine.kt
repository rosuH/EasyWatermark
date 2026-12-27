package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.text.font.FontFamily
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import java.io.File

/**
 * Immutable per-item Desktop render snapshot (C2).
 *
 * Freezes config, prefs, and CLAMP fractional offset before asynchronous IO. Offsets have **no
 * defaults** — callers must pass the selected [ImageInfo] snapshot or an explicit center for
 * headless/no-session fixtures. Does not own bytes, files, Session, or mutable [ImageInfo].
 */
data class DesktopRenderRequest(
    val config: WaterMark,
    val prefs: UserPreferences,
    val offsetX: Float,
    val offsetY: Float,
)

/**
 * Desktop render-and-write spine: the single Text/Icon compose+encode+write path.
 *
 * Callers choose destination (preview temp, exact path, unique export, headless default) and pass
 * an exact [File]. Synchronous; callers own dispatchers. Paint goes through
 * [DesktopWatermarkComposer.composeRealImage] → [CommonWatermarkPipeline].
 *
 * **G1:** final bytes are published via [DesktopAtomicFileWrite] (temp → sync → atomic replace),
 * so a failed publish never leaves a half-written public [target] when an older file existed.
 */
data class DesktopSavedImage(
    val output: MediaRef,
    val format: ImageFormat,
    val width: Int,
    val height: Int,
    val outputByteCount: Int,
)

object DesktopRenderSaveSpine {

    /**
     * Render [request] over [imageBytes] and write to [target].
     *
     * @param writeHooks optional G1 fault-injection seam for tests (production default no-ops).
     * @param icons where an Image-mode icon comes from; a batch passes one source for all its photos and
     *   releases it. Without one, the icon is decoded for this call and freed with it.
     * @throws IllegalArgumentException blank Image-mode icon path ([DesktopSaveDecision.EMPTY_ICON_MESSAGE])
     * @throws IllegalArgumentException missing/unreadable icon file
     * @throws Exception decode/render/encode/IO failures from the composer stack
     */
    fun renderAndSave(
        imageBytes: ByteArray,
        request: DesktopRenderRequest,
        target: File,
        writeHooks: DesktopAtomicFileWrite.Hooks = DesktopAtomicFileWrite.Hooks(),
        fontFamily: FontFamily? = FontFamily.Default,
        icons: DesktopExportIcon? = null,
    ): DesktopSavedImage {
        fun composed(icon: ImageBitmap?) = DesktopWatermarkComposer.composeRealImage(
            imageBytes = imageBytes,
            request = request,
            icon = icon,
            fontFamily = fontFamily,
        )
        val composed = when (val plan = DesktopSaveDecision.renderPlan(request.config.markMode, request.config.iconUri.value)) {
            is DesktopRenderPlan.Icon -> {
                val source = icons ?: DesktopExportIcon()
                try {
                    source.use(File(plan.iconPath), ::composed)
                } finally {
                    if (icons == null) source.release()
                }
            }
            DesktopRenderPlan.Text -> composed(icon = null)
        }
        target.parentFile?.mkdirs()
        DesktopAtomicFileWrite.publish(target, composed.png, writeHooks)
        return DesktopSavedImage(
            output = MediaRef(target.absolutePath),
            format = request.prefs.outputFormat,
            width = composed.width,
            height = composed.height,
            outputByteCount = composed.png.size,
        )
    }
}
