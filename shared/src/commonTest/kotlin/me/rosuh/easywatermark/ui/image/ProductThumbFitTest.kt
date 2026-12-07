package me.rosuh.easywatermark.ui.image

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProductThumbFitTest {

    @Test
    fun usableSquareThumb_keepsFourByThree_rejectsSlivers() {
        assertTrue(ProductThumbFit.isUsableSquareThumb(128, 128, 128))
        assertTrue(ProductThumbFit.isUsableSquareThumb(128, 96, 128))
        assertFalse(ProductThumbFit.isUsableSquareThumb(128, 95, 128))
        assertFalse(ProductThumbFit.isUsableSquareThumb(128, 72, 128))
        assertFalse(ProductThumbFit.isUsableSquareThumb(17, 128, 128))
        assertFalse(ProductThumbFit.isUsableSquareThumb(0, 128, 128))
        assertFalse(ProductThumbFit.isUsableSquareThumb(128, 128, 0))
    }

    @Test
    fun uprightRotationDegrees_normalisesMediaStoreOrientation() {
        assertEquals(0, ProductThumbFit.uprightRotationDegrees(null))
        assertEquals(0, ProductThumbFit.uprightRotationDegrees(0))
        assertEquals(90, ProductThumbFit.uprightRotationDegrees(90))
        assertEquals(180, ProductThumbFit.uprightRotationDegrees(180))
        // EXIF 8 (ROTATE_270) scans as ORIENTATION=270 on API < 29.
        assertEquals(270, ProductThumbFit.uprightRotationDegrees(270))
        assertEquals(270, ProductThumbFit.uprightRotationDegrees(-90))
        assertEquals(0, ProductThumbFit.uprightRotationDegrees(360))
        assertEquals(90, ProductThumbFit.uprightRotationDegrees(450))
        assertEquals(0, ProductThumbFit.uprightRotationDegrees(45))
    }

    @Test
    fun inSampleSizeForCrop_keepsShortEdge() {
        assertEquals(8, ProductThumbFit.inSampleSizeForCrop(1080, 8000, 128))
        assertEquals(16, ProductThumbFit.inSampleSizeForCrop(4000, 3000, 128))
        assertEquals(4, ProductThumbFit.inSampleSizeForCrop(3200, 800, 128))
        assertEquals(2, ProductThumbFit.inSampleSizeForCrop(480, 320, 128))
        assertEquals(1, ProductThumbFit.inSampleSizeForCrop(100, 80, 128))
        assertEquals(1, ProductThumbFit.inSampleSizeForCrop(128, 128, 128))
    }

    @Test
    fun inSampleSizeForCrop_capsLongEdgeAndHandlesLimits() {
        assertEquals(16, ProductThumbFit.inSampleSizeForCrop(49_861, 1_350, 128))
        assertEquals(64, ProductThumbFit.inSampleSizeForCrop(1_080, 200_000, 256))
        assertEquals(1 shl 19, ProductThumbFit.inSampleSizeForCrop(Int.MAX_VALUE, 256, 256))
        assertEquals(1 shl 30, ProductThumbFit.inSampleSizeForCrop(Int.MAX_VALUE, 256, 256, maxLongEdgePx = 1))
        assertEquals(1 shl 30, ProductThumbFit.inSampleSizeForCrop(Int.MAX_VALUE, Int.MAX_VALUE, 1))
        assertEquals(1, ProductThumbFit.inSampleSizeForCrop(0, 100, 128))
        assertEquals(1, ProductThumbFit.inSampleSizeForCrop(100, -1, 128))
    }
}
