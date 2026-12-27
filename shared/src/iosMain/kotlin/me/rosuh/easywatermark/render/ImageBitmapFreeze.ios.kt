package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.skiaCanvas
import org.jetbrains.skia.ColorType

internal actual fun ImageBitmap.freezePixels() {
    asSkiaBitmap().setImmutable()
}

internal actual fun Canvas.closeTarget() = skiaCanvas.close()

internal actual fun ImageBitmap.releasePixels() = asSkiaBitmap().close()

internal actual fun ImageBitmap.isReleased(): Boolean = asSkiaBitmap().isClosed

internal actual fun ImageBitmap.isInPlaceTarget(): Boolean {
    val bitmap = asSkiaBitmap()
    return !bitmap.isClosed && !bitmap.isImmutable &&
        (bitmap.colorType == ColorType.BGRA_8888 || bitmap.colorType == ColorType.RGBA_8888) &&
        bitmap.colorSpace?.isSRGB != false
}

internal actual fun ImageBitmap.pixelSource(): Any = asSkiaBitmap()

internal actual fun ImageBitmap.pixelGeneration(): Int = asSkiaBitmap().generationId
