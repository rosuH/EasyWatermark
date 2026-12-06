package me.rosuh.easywatermark.ui.image

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.ui.image.ProductThumbFadePolicy.step
import me.rosuh.easywatermark.ui.image.ProductThumbFadeStep.FadeIn
import me.rosuh.easywatermark.ui.image.ProductThumbFadeStep.Hide
import me.rosuh.easywatermark.ui.image.ProductThumbFadeStep.Keep
import me.rosuh.easywatermark.ui.image.ProductThumbFadeStep.Show
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.Empty
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.Failed
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.Loaded
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.LoadedFromMemoryCache
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.LoadingBlank
import me.rosuh.easywatermark.ui.image.ProductThumbLoadEvent.LoadingFromCache
import me.rosuh.easywatermark.ui.theme.EwmMotion
import me.rosuh.easywatermark.ui.theme.MotionPolicy

class ProductThumbFadePolicyTest {

    private val full = ProductThumbFadePolicy.durationMs(MotionPolicy.Full)

    @Test
    fun aRealLoad_afterABlankWell_fadesIn() {
        assertEquals(Hide, step(LoadingBlank, blankShown = false, fadeMs = full))
        assertEquals(FadeIn, step(Loaded, blankShown = true, fadeMs = full))
    }

    @Test
    fun aMemoryCacheHit_showsAtOnce() {
        // Resolved as the Success itself, after a blank Loading or not.
        assertEquals(Show, step(LoadedFromMemoryCache, blankShown = false, fadeMs = full))
        assertEquals(Show, step(LoadedFromMemoryCache, blankShown = true, fadeMs = full))
        // Or as the cached placeholder of the Loading before it: already visible, so no fade after.
        assertEquals(Show, step(LoadingFromCache, blankShown = false, fadeMs = full))
        assertEquals(Show, step(Loaded, blankShown = false, fadeMs = full))
    }

    @Test
    fun motionOff_isAHardCut() {
        assertEquals(0, ProductThumbFadePolicy.durationMs(MotionPolicy.Off))
        assertEquals(Show, step(Loaded, blankShown = true, fadeMs = ProductThumbFadePolicy.durationMs(MotionPolicy.Off)))
    }

    @Test
    fun durations_areDurQuickThroughTheMotionPolicy() {
        assertEquals(EwmMotion.Default.durQuick, full)
        // Reduced keeps fades, shortened (ADR-0044-D2: durations × 0.4).
        val reduced = ProductThumbFadePolicy.durationMs(MotionPolicy.Reduced)
        assertEquals((EwmMotion.Default.durQuick * 0.4f).toInt(), reduced)
        assertEquals(FadeIn, step(Loaded, blankShown = true, fadeMs = reduced))
    }

    @Test
    fun emptyKeeps_andAnErrorShowsSoARetryStartsClean() {
        assertEquals(Keep, step(Empty, blankShown = false, fadeMs = full))
        assertEquals(Keep, step(Empty, blankShown = true, fadeMs = full))
        assertEquals(Show, step(Failed, blankShown = true, fadeMs = full))
    }
}
