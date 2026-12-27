package me.rosuh.easywatermark.perf;

import androidx.compose.ui.graphics.drawscope.DrawScope;

import me.rosuh.easywatermark.ui.LiveOverlayPreviewKt;
import me.rosuh.easywatermark.ui.OverlayCell;

/**
 * Calls the preview draw entry points of {@code :shared} that Kotlin marks {@code internal}, so
 * {@link CorePathPerfTest} times the shipped functions rather than a copy. Test-only.
 */
final class PerfOverlayShim {
    private PerfOverlayShim() {
    }

    static void drawLiveOverlayLayer(DrawScope scope, int photoWidth, int photoHeight, OverlayCell overlay) {
        LiveOverlayPreviewKt.drawLiveOverlayLayer(scope, photoWidth, photoHeight, overlay);
    }

    static void drawOverlayTiles(DrawScope scope, OverlayCell overlay, float destWidth, float destHeight) {
        LiveOverlayPreviewKt.drawOverlayTiles(scope, overlay, destWidth, destHeight);
    }
}
