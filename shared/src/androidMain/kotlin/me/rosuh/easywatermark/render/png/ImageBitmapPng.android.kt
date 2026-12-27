package me.rosuh.easywatermark.render.png

import androidx.compose.ui.graphics.ImageBitmap

internal actual fun ImageBitmap.asPngRows(): PngRowSource = readPixelsAsPngRows()
