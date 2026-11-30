package me.rosuh.easywatermark.ui.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.geometry.Size
import me.rosuh.easywatermark.ui.kit.foundation.EwmHairlineWidth
import me.rosuh.easywatermark.ui.theme.EwmSize

/**
 * Where the live preview reports the photo's on-screen rectangle so the stage can draw the crop
 * marks outside it (Stage page: the marks follow the photo's corners, also when zoomed). The preview
 * owns the fit, zoom and pan; it registers [reader] (the photo rect in its gesture surface, read in
 * the stage's draw phase so zoom and pan only redraw) and its [surface] coordinates. Reporting only:
 * nothing here feeds back into gestures or layout.
 */
internal class StagePhotoFrameSink {
    /** The preview's gesture surface; set from its `onGloballyPositioned`. */
    var surface: LayoutCoordinates? = null

    /** Returns the photo rect in [surface]'s pixels, or null before the first layout. */
    var reader: (() -> Rect?)? by mutableStateOf(null)

    /** The photo rect in [stage]'s pixels, or null when no live photo is shown. */
    fun rectIn(stage: LayoutCoordinates): Rect? {
        val source = surface?.takeIf { it.isAttached && stage.isAttached } ?: return null
        val rect = reader?.invoke() ?: return null
        // Both corners: the stage may show the preview scaled while it holds its size (typing).
        return Rect(stage.localPositionOf(source, rect.topLeft), stage.localPositionOf(source, rect.bottomRight))
    }
}

internal val LocalStagePhotoFrameSink = staticCompositionLocalOf<StagePhotoFrameSink?> { null }

/**
 * The crop marks (guide 03) around [rect]: hairline arms of `crop-mark-arm` on the extension of each
 * edge, `crop-mark-gap` from the corner, in [color]. The same geometry as the kit's
 * `Modifier.ewmCropMarks()`, drawn at a rectangle the stage does not lay out itself.
 */
internal fun DrawScope.drawStageCropMarks(rect: Rect, color: Color) {
    val hair = EwmHairlineWidth.toPx()
    val arm = EwmSize.Default.cropMarkArm.toPx()
    val gap = EwmSize.Default.cropMarkGap.toPx()
    val across = Size(arm, hair)
    val down = Size(hair, arm)
    val l = rect.left
    val t = rect.top
    val r = rect.right
    val b = rect.bottom
    drawRect(color, Offset(l - gap - arm, t), across)
    drawRect(color, Offset(r + gap, t), across)
    drawRect(color, Offset(l - gap - arm, b - hair), across)
    drawRect(color, Offset(r + gap, b - hair), across)
    drawRect(color, Offset(l, t - gap - arm), down)
    drawRect(color, Offset(r - hair, t - gap - arm), down)
    drawRect(color, Offset(l, b + gap), down)
    drawRect(color, Offset(r - hair, b + gap), down)
}
