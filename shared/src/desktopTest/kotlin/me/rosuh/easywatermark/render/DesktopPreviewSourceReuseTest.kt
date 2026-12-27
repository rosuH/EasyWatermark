package me.rosuh.easywatermark.render

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.model.WaterMark
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DesktopPreviewSourceReuseTest {

    @BeforeTest
    fun enableProbe() {
        PreviewSourceReuseProbe.enabled = true
        PreviewSourceReuseProbe.reset()
    }

    @AfterTest
    fun silenceProbe() {
        PreviewSourceReuseProbe.enabled = false
        PreviewSourceReuseProbe.reset()
    }

    /**
     * What the window text was read for here (one paint per change, the photo and its overlay together,
     * neighbours after the photo on screen, decodes off the main thread) is tested on the class that
     * does it now: DesktopEditorPreviewTest. The window itself must not paint beside it.
     */
    @Test
    fun desktopWindow_leavesThePreviewToDesktopEditorPreview() {
        val window = desktopWindowSource()
        for (call in listOf("applyConfig(change)", "select(info.uri)", "commitOffset(photoRef", "setPaneSize(size)", "textDraft = textDraft")) {
            assertTrue("editorPreview.$call" in window, "the window must hand over $call")
        }
        // The photo is closed when nobody shows it any more, so the one drawn has to be registered.
        assertTrue("editorPreview.layersOnScreen()" in window && !Regex("editorPreview\\.layers\\b").containsMatchIn(window))
        for (own in listOf("PreviewImageRepository", "DraftRenderConflator", "DesktopPreviewRaster", "DesktopImageDecoder", "showSourceWhileComposing", "renderWatermarked")) {
            assertTrue(own !in window, "$own belongs to DesktopEditorPreview")
        }
    }

    @Test
    fun productAsyncImage_retriesCoilError() {
        val cwd = java.io.File(System.getProperty("user.dir")!!)
        val src = listOf(
            java.io.File(cwd, "src/commonMain/kotlin/me/rosuh/easywatermark/ui/image/ProductAsyncImage.kt"),
            java.io.File(cwd, "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/image/ProductAsyncImage.kt"),
        ).first { it.isFile }.readText()
        assertTrue("shouldRetry" in src)
        assertTrue("retryTick" in src)
        assertTrue("warmProductThumbs" !in desktopWindowSource())
    }

    private fun desktopWindowSource(): String {
        val cwd = java.io.File(System.getProperty("user.dir")!!)
        return listOf(
            java.io.File(cwd, "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt"),
            java.io.File(cwd.parentFile, "desktopApp/src/main/kotlin/me/rosuh/easywatermark/desktop/DesktopWindow.kt"),
        ).first { it.isFile }.readText()
    }

    @Test
    fun secondConfigPaint_samePathAndBucket_decodesSourceOnce() = runBlocking {
        val dir = File("build/preview-source-reuse-desktop").apply { mkdirs() }
        val file = File(dir, "src.png")
        writePng(file, 800, 600)
        val bytes = file.readBytes()
        val repo = PreviewImageRepository<ImageBitmap>(
            ownerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            approxBytes = { PreviewImageRepository.approxImageBitmapBytes(it) },
        )
        val bucket = 720
        val srcKey = PreviewKey(file.absolutePath, bucket, PreviewPurpose.SourcePlaceholder)
        val wmKey = PreviewKey(file.absolutePath, bucket, PreviewPurpose.Watermarked)
        val wm = WaterMark.default

        val source = repo.load(srcKey) {
            DesktopPreviewRaster.decodeSourcePlaceholder(bytes, bucket)
        }
        assertNotNull(source)
        val first = DesktopPreviewRaster.renderWatermarked(
            imageBytes = ByteArray(0),
            waterMark = wm,
            offsetX = 0.5f,
            offsetY = 0.5f,
            maxEdgePx = bucket,
            background = source,
        )
        repo.load(wmKey) { first }
        repo.clearPurpose(PreviewPurpose.Watermarked)

        val reused = repo.load(srcKey) { error("second paint must not decode Source") }
        assertNotNull(reused)
        DesktopPreviewRaster.renderWatermarked(
            imageBytes = ByteArray(0),
            waterMark = wm.copy(textSize = wm.textSize + 4f),
            offsetX = 0.5f,
            offsetY = 0.5f,
            maxEdgePx = bucket,
            background = reused,
        )

        val snap = PreviewSourceReuseProbe.snapshot()
        assertEquals(1, snap.sourceDecodes, "same path+bucket must decode Source once, got $snap")
        assertTrue(snap.composes >= 2, "both paints must compose, got $snap")
        repo.close()
    }

    @Test
    fun neighborPrefetch_n5Focus2_canPeekPlusMinusTwo() = runBlocking {
        val dir = File("build/preview-source-reuse-desktop").apply { mkdirs() }
        val repo = PreviewImageRepository<ImageBitmap>(
            ownerScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            approxBytes = { PreviewImageRepository.approxImageBitmapBytes(it) },
        )
        val bucket = 320
        val paths = (0 until 5).map { i ->
            File(dir, "n$i.png").also { writePng(it, 160, 120) }.absolutePath
        }
        val focus = 2
        val frame = ImageBitmap(160, 120, ImageBitmapConfig.Argb8888)
        repo.putForTests(PreviewKey(paths[focus], bucket, PreviewPurpose.Watermarked), frame)
        for (i in neighborIndices(focus, paths.size)) {
            repo.putForTests(PreviewKey(paths[i], bucket, PreviewPurpose.Watermarked), frame)
        }
        for (i in neighborIndices(focus, paths.size)) {
            assertNotNull(
                repo.peekCached(PreviewKey(paths[i], bucket, PreviewPurpose.Watermarked)),
                "neighbor $i must be peekable after focus±2 warm",
            )
        }
        repo.close()
    }

    private fun writePng(file: File, width: Int, height: Int) {
        val img = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val g = img.createGraphics()
        g.color = java.awt.Color(32, 64, 96)
        g.fillRect(0, 0, width, height)
        g.dispose()
        ByteArrayOutputStream().use { out ->
            ImageIO.write(img, "png", out)
            file.writeBytes(out.toByteArray())
        }
    }
}
