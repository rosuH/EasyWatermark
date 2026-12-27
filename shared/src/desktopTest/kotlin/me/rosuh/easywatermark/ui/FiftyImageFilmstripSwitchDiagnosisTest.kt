package me.rosuh.easywatermark.ui

import java.io.File
import kotlin.math.ceil
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import me.rosuh.easywatermark.ui.theme.previewCrossfadeDurationMs
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget

/**
 * Structural + budget diagnosis for filmstrip scroll / image switch at ~50 images.
 *
 * R1 (2026-08-12): raised WM budgets so focus+±2 at 1080 fits; still cannot hold all 50 at 720.
 * R3: host no longer warms FilmstripRepo — Coil ProductAsyncImage owns filmstrip UI.
 */
class FiftyImageFilmstripSwitchDiagnosisTest {

    @Test
    fun previewCrossfade_isHardCut_zeroMs() {
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Full, aspectDelta = 0f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Reduced, aspectDelta = 0.5f))
        assertEquals(0, previewCrossfadeDurationMs(MotionPolicy.Off, aspectDelta = 1f))
    }

    @Test
    fun watermarkedCache_cannotHoldFiftyPreviews_butNeighborWindowFitsAtCurrentLongEdge() {
        val repoSrc = readFirst(
            "shared/src/commonMain/kotlin/me/rosuh/easywatermark/render/PreviewImageRepository.kt",
            "src/commonMain/kotlin/me/rosuh/easywatermark/render/PreviewImageRepository.kt",
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/render/IosPreviewImageRepository.kt",
            "src/iosMain/kotlin/me/rosuh/easywatermark/render/IosPreviewImageRepository.kt",
        )
        val entryCap = Regex(
            """DEFAULT_WATERMARKED_ENTRIES_MAX:\s*Int\s*=\s*(\d+)""",
        ).find(repoSrc)!!.groupValues[1].toInt()
        val floorMiB = Regex(
            """DEFAULT_WATERMARKED_BYTES_MAX:\s*Long\s*=\s*(\d+)L\s*\*\s*1024\s*\*\s*1024""",
        ).find(repoSrc)!!.groupValues[1].toLong()
        assertEquals(48, entryCap)
        assertEquals(48L, floorMiB)
        assertEquals(1920, PreviewResolutionPolicy.PHONE_PREVIEW_MAX_LONG_EDGE_PX)

        val highMem = 8L shl 30
        for (edge in listOf(
            PreviewResolutionPolicy.BUCKET_720,
            PreviewResolutionPolicy.BUCKET_1080,
            PreviewResolutionPolicy.BUCKET_1440,
            PreviewResolutionPolicy.BUCKET_1920,
        )) {
            val caps = PreviewWorkingSetBudget.caps(edge, highMem)
            // bytesPerFrame is the worst-case (square) fence, not a frame prediction, so capacity
            // claims have to be measured against a real 4:3 frame at this long edge.
            val realFrame = edge.toLong() * ceil(edge * 3.0 / 4.0).toLong() * 4L
            val byBytes = (caps.sourceBytesMax / realFrame).toInt()
            val effective = minOf(caps.sourceEntriesMax, byBytes)
            assertTrue(
                effective < 50,
                "edge=$edge effective capacity $effective must be << 50 images",
            )
            if (edge == PreviewResolutionPolicy.BUCKET_720) {
                val watermarked = (caps.watermarkedBytesMax / realFrame).toInt()
                assertTrue(watermarked >= 20, "floor: ≥20×720 WM frames by bytes (got $watermarked)")
            }
            // Entry count, not bytes, holds residency at focus + ±2 and one CLAMP draft.
            assertEquals(
                PreviewWorkingSetBudget.WORKING_SET_FRAMES + 1,
                effective,
                "edge=$edge: the working set must be the binding cap",
            )
            assertTrue(
                realFrame * 5 <= caps.sourceBytesMax,
                "edge=$edge: focus+±2 must fit sourceBytesMax",
            )
            assertTrue(
                realFrame * 5 <= caps.jointBytesMax,
                "edge=$edge: focus+±2 must fit joint budget",
            )
        }
    }

    @Test
    fun iosHost_filmstripUiUsesCoil_andNoFilmstripRepoWarmPath() {
        val host = readIos("IosProductRootHost.kt")
        assertTrue(
            host.contains("ProductAsyncImage(") && host.contains("ProductThumb("),
            "editor filmstrip thumbs must use ProductAsyncImage/ProductThumb",
        )
        val produceCalls = Regex("""\bproduceState\s*[({]""").findAll(host).count()
        assertEquals(
            0,
            produceCalls,
            "produceState must not drive filmstrip UI after Coil migration (found $produceCalls)",
        )
        // R3: dead dual path removed.
        assertFalse(
            host.contains("prefetchFilmstripThumbs"),
            "host must not full-strip filmstrip-repo prefetch",
        )
        assertFalse(
            host.contains("ensureFocusFilmstripThumb"),
            "host must not warm repository Filmstrip purpose on focus",
        )
        assertFalse(
            host.contains("decodeFilmstripThumb"),
            "host must not ImageIO-decode into FilmstripRepo for UI",
        )
        assertFalse(
            host.contains("awaitLastFilmstripPrefetchForTests"),
            "test seam for dead prefetch must be gone",
        )
        assertTrue(
            Regex("""thumbnail = remember \{ \{ [^\n]*FilmstripThumbnail\(""").containsMatchIn(host),
            "the filmstrip thumbnail must be one remembered function, or every host pass runs all visible slots again",
        )
        val thumbnail = host.substringAfter("private fun FilmstripThumbnail(", "").substringBefore("\n    }\n")
        assertTrue(
            thumbnail.contains("ProductAsyncImage(") && thumbnail.contains("ProductThumb("),
            "the filmstrip thumbnail must be ProductAsyncImage (Coil)",
        )
        // Coil-only comment / R3 marker present for reviewers.
        assertTrue(
            host.contains("Coil-only") || host.contains("R3"),
            "host should document Coil-only filmstrip (R3)",
        )
    }

    @Test
    fun iosHost_switchPath_awaitsSelectAndRastersOnMiss_withNeighborOnlyPrefetch() {
        val host = readIos("IosProductRootHost.kt")
        assertTrue(host.contains("AppIntent.SelectCurrent"))
        assertTrue(host.contains("renderPreviewForCurrentSelection"))
        assertTrue(host.contains("prefetchNeighborWatermarkedPreviews"))
        assertTrue(
            host.contains("neighborIndices(") || host.contains("listOf(-2, -1, 1, 2)"),
            "neighbor prefetch window must be ±2",
        )
        // Neighbor raster must hop Default — repository completion is host Main.
        val neighborFn = host.indexOf("private suspend fun warmNeighborWatermarkedPreviews")
        assertTrue(neighborFn >= 0, "missing warmNeighborWatermarkedPreviews")
        val neighborBody = host.substring(neighborFn, (neighborFn + 2800).coerceAtMost(host.length))
        assertTrue(
            neighborBody.contains("withContext(Dispatchers.Default)") &&
                neighborBody.contains("decodeSourcePlaceholder") &&
                "renderWatermarked" !in neighborBody,
            "neighbor prefetch must hop Default for Source decode and must not bake Watermarked",
        )
        assertTrue(
            host.contains("applyPreviewWorkingSetCaps") &&
                host.contains("PreviewWorkingSetBudget.caps"),
            "host byte caps must follow PreviewWorkingSetBudget at the current preview long-edge",
        )
        assertTrue(
            host.contains("never full-strip") || host.contains("never full strip") ||
                host.contains("Neighbor WM prefetch"),
            "neighbor path must stay non-full-strip",
        )
        val fetcher = readIosImage("ProductThumbFetcher.ios.kt")
        assertTrue(
            fetcher.contains("SourceFetchResult"),
            "iOS ProductThumbFetcher must hand a file source to Coil decoders",
        )
        val heif = readFirst(
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/IosHeifImageDecoder.kt",
            "src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/IosHeifImageDecoder.kt",
        )
        assertTrue(heif.contains("IosImageIODecoder.decodeThumbnailBitmapWithMetadata"))
        assertFalse(
            heif.contains("IosImageIODecoder.metadata("),
            "HEIF Coil decoder must not open a second CGImageSource via metadata(path)",
        )
        assertFalse(
            heif.contains("allocPixels"),
            "HEIF Coil decoder must not extra-copy ImageIO pixels into a second Bitmap",
        )
        assertTrue(
            heif.contains("policy.resolveIsSampled"),
            "HEIF decoder must take isSampled from IosHeifDecodePolicy",
        )
        val policy = readFirst(
            "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/IosHeifDecodePolicy.kt",
            "src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/IosHeifDecodePolicy.kt",
        )
        assertTrue(
            policy.contains("sampled = SampledMode.Never"),
            "ProductUi HEIF must be Never-sampled so LazyRow memory-hits",
        )
    }

    @Test
    fun filmstrip_settlePublishesSelection_withSnapFling() {
        val strip = readCommonUi("editor/EditorPhoneFilmstrip.kt")
        assertTrue(strip.contains("rememberSnapFlingBehavior"))
        assertTrue(strip.contains("shouldPublishOnSettle"))
        assertTrue(strip.contains("onItemSelectedState.value(target)"))
        assertFalse(strip.contains("LazyLayoutCacheWindow"))
        assertFalse(strip.contains("beyondBoundsItemCount"))
    }

    private fun readIos(name: String): String = readFirst(
        "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/$name",
        "src/iosMain/kotlin/me/rosuh/easywatermark/ui/$name",
    )

    private fun readIosImage(name: String): String = readFirst(
        "shared/src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/$name",
        "src/iosMain/kotlin/me/rosuh/easywatermark/ui/image/$name",
    )

    private fun readCommonUi(name: String): String = readFirst(
        "shared/src/commonMain/kotlin/me/rosuh/easywatermark/ui/$name",
        "src/commonMain/kotlin/me/rosuh/easywatermark/ui/$name",
    )

    private fun readFirst(vararg rel: String): String {
        val hit = rel.map { File(it) }.firstOrNull { it.isFile }
            ?: error("missing source among ${rel.toList()} cwd=${File(".").absolutePath}")
        return hit.readText()
    }
}
