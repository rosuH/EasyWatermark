package me.rosuh.easywatermark.render

import android.graphics.Bitmap
import android.os.Build
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap

internal actual fun ImageBitmap.freezePixels() = Unit

internal actual fun Canvas.closeTarget() = Unit

internal actual fun ImageBitmap.releasePixels() = asAndroidBitmap().recycle()

internal actual fun ImageBitmap.isReleased(): Boolean = asAndroidBitmap().isRecycled

internal actual fun ImageBitmap.isInPlaceTarget(): Boolean {
    val bitmap = asAndroidBitmap()
    return !bitmap.isRecycled && bitmap.isMutable && bitmap.config == Bitmap.Config.ARGB_8888 &&
        (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || bitmap.colorSpace?.isSrgb != false)
}

internal actual fun ImageBitmap.pixelSource(): Any = asAndroidBitmap()

internal actual fun ImageBitmap.pixelGeneration(): Int = asAndroidBitmap().generationId
