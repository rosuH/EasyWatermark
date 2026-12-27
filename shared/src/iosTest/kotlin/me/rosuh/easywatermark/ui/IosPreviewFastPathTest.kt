@file:OptIn(
    kotlinx.cinterop.ExperimentalForeignApi::class,
    kotlinx.coroutines.ExperimentalCoroutinesApi::class,
)

package me.rosuh.easywatermark.ui

import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.IosUserConfigBridge
import me.rosuh.easywatermark.data.repo.IosWatermarkConfigBridge
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.render.IosDecodePurposeProbe
import me.rosuh.easywatermark.render.IosImageIOOwnershipProbe
import me.rosuh.easywatermark.render.IosWatermarkRenderer
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.IosAppServices
import me.rosuh.easywatermark.session.IosAssetIdentityRegistry
import me.rosuh.easywatermark.session.IosPickGenerationGate
import me.rosuh.easywatermark.session.IosSourceStager
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import platform.Foundation.NSUUID
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** The editor preview does each piece of work once, and shows what is in memory in the same call. */
class IosPreviewFastPathTest {

    private val mainDispatcher = UnconfinedTestDispatcher()

    @BeforeTest
    fun installMain() {
        Dispatchers.setMain(mainDispatcher)
        IosPickGenerationGate.resetForTests()
        IosAssetIdentityRegistry.resetForTests()
    }

    @AfterTest
    fun resetMainDispatcher() {
        IosAssetIdentityRegistry.resetForTests()
        Dispatchers.resetMain()
    }

    @Test
    fun previewBucket_isOnePerPane() {
        fun bucket(w: Int, h: Int, density: Float, max: Int) = iosPreviewBucket(w, h, density, 320f, max)

        assertNull(bucket(0, 0, 3f, 1920), "no size yet")
        assertEquals(1920, bucket(1179, 2556, 3f, 1920), "phone")
        assertEquals(1920, bucket(2556, 1179, 3f, 1920), "phone, rotated: nothing to decode again")
        // 13" iPad: the inspector takes 640 px of the 2752 in landscape.
        assertEquals(2560, bucket(2752, 2064, 2f, 3840))
        assertEquals(3840, bucket(2064, 2752, 2f, 3840))
        // 11" iPad.
        assertEquals(1920, bucket(2420, 1668, 2f, 3840))
        assertEquals(2560, bucket(1668, 2420, 2f, 3840))
        // A narrow split-view window has no inspector.
        assertEquals(2560, bucket(750, 2420, 2f, 3840))
    }

    @Test
    fun opacityTick_isPaintedInTheSameCall_withoutDecode() = withHost(photos = 1) { host, _ ->
        awaitLive(host)
        val decodes = sourceDecodes()

        host.applyLiveConfigEdit(WatermarkConfigChange.AlphaPercent(40f))

        assertEquals(102 / 255f, host.previewIdentityForTests().overlayAlpha)
        assertEquals(decodes, sourceDecodes())
    }

    @Test
    fun sizeTicks_keepTheLayers_andTheNewestOneWins() = withHost(photos = 1) { host, services ->
        awaitLive(host)
        val decodes = sourceDecodes()

        for (size in 20..40) {
            host.applyLiveConfigEdit(WatermarkConfigChange.TextSize(size.toFloat()))
            assertTrue(host.previewIdentityForTests().overlayPresent, "a tick must not blank the preview")
        }
        // The last cell is new: painted by the queue, then opacity uses it from memory.
        assertEquals(40f, services.session.launchScreenUiStateFlow.value.waterMark.textSize)
        pumpUntil { host.renderedTextSizeForTests() == 40f }
        assertEquals(40f, host.renderedTextSizeForTests())
        assertEquals(decodes, sourceDecodes())
    }

    @Test
    fun switchToAWarmPhoto_isOnScreenBeforeItSuspends() = withHost(photos = 3) { host, services ->
        awaitLive(host)
        val paths = services.session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value }
        pumpUntil { host.previewIdentityForTests().placeholderCachePaths.containsAll(paths) }
        val decodes = sourceDecodes()

        val job = CoroutineScope(Dispatchers.Main).launch(start = CoroutineStart.UNDISPATCHED) {
            assertEquals("source", host.switchImageAndAwaitForTests(paths[1], awaitNeighbors = false).hit)
        }

        val shown = host.previewIdentityForTests()
        assertEquals(paths[1], shown.previewSourcePath)
        assertTrue(shown.overlayPresent)
        job.join()
        assertEquals(decodes, sourceDecodes())
    }

    @Test
    fun neighborsWarmUpAfterTheFirstPreview_andSurviveSliderTicks() = withHost(photos = 3) { host, services ->
        awaitLive(host)
        repeat(30) { host.applyLiveConfigEdit(WatermarkConfigChange.AlphaPercent(20f + it)) }

        val paths = services.session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value }
        pumpUntil { host.previewIdentityForTests().placeholderCachePaths.containsAll(paths) }

        assertEquals(paths.toSet(), host.previewIdentityForTests().placeholderCachePaths)
        assertEquals(3, sourceDecodes(), "each photo is decoded once")
    }

    @Test
    fun memoryWarning_endsTheNeighborWarmUp() {
        val decoding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var decodes = 0
        // The first decode is the shown photo, the second its nearest neighbor.
        IosImageIOOwnershipProbe.throwAfterCreateForTests = {
            if (++decodes == 2) {
                decoding.complete(Unit)
                runBlocking { release.await() }
            }
        }
        try {
            withHost(photos = 4) { host, services ->
                pumpUntil { decoding.isCompleted }
                assertTrue(decoding.isCompleted, "the warm-up has started")

                host.onMemoryWarning()
                release.complete(Unit)

                withContext(Dispatchers.Default) { delay(300) }
                assertEquals(2, sourceDecodes(), "no further neighbor is decoded")
                val focus = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
                assertEquals(setOf(focus), host.previewIdentityForTests().placeholderCachePaths)
            }
        } finally {
            release.complete(Unit)
            IosImageIOOwnershipProbe.throwAfterCreateForTests = null
        }
    }

    @Test
    fun memoryWarning_leavesThePhotoAndItsOverlayOnScreen_andDecodesNothing() = withHost(photos = 3) { host, services ->
        awaitLive(host)
        val paths = services.session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value }
        pumpUntil { host.previewIdentityForTests().placeholderCachePaths.containsAll(paths) }
        val decodes = sourceDecodes()

        repeat(3) { host.onMemoryWarning() }

        withContext(Dispatchers.Default) { delay(300) }
        val shown = host.previewIdentityForTests()
        val focus = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
        assertEquals(focus, shown.previewSourcePath)
        assertTrue(shown.overlayPresent, "nothing else would paint the photo again")
        assertEquals(setOf(focus), shown.placeholderCachePaths, "the neighbors are gone")
        assertEquals(decodes, sourceDecodes())

        // The next edit uses the photo on screen.
        host.applyLiveConfigEdit(WatermarkConfigChange.TextSize(37f))
        pumpUntil { host.renderedTextSizeForTests() == 37f }
        assertEquals(37f, host.renderedTextSizeForTests())
        assertEquals(decodes, sourceDecodes())
    }

    @Test
    fun memoryWarning_duringAnEdit_endsWithTheNewConfig() = withHost(photos = 1) { host, _ ->
        awaitLive(host)
        val decodes = sourceDecodes()

        host.applyLiveConfigEdit(WatermarkConfigChange.TextSize(37f))
        host.onMemoryWarning()

        pumpUntil { host.renderedTextSizeForTests() == 37f }
        assertEquals(37f, host.renderedTextSizeForTests())
        assertTrue(host.previewIdentityForTests().overlayPresent)
        assertEquals(decodes, sourceDecodes())
    }

    @Test
    fun memoryWarning_whileThePhotoIsDecoded_endsWithLayers() {
        val decoding = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        try {
            withHost(photos = 1, renderPreview = false) { host, services ->
                val path = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
                IosDecodePurposeProbe.resetForTests()
                IosImageIOOwnershipProbe.throwAfterCreateForTests = {
                    decoding.complete(Unit)
                    runBlocking { release.await() }
                }
                val paint = CoroutineScope(Dispatchers.Main).launch { host.bindImportFocusForTests(path) }
                pumpUntil { decoding.isCompleted }
                assertTrue(decoding.isCompleted, "the decode has started")

                host.onMemoryWarning()
                release.complete(Unit)
                paint.join()

                assertEquals(path, host.previewIdentityForTests().previewSourcePath)
                assertTrue(host.previewIdentityForTests().overlayPresent)
                assertEquals(1, sourceDecodes())
            }
        } finally {
            release.complete(Unit)
            IosImageIOOwnershipProbe.throwAfterCreateForTests = null
        }
    }

    @Test
    fun memoryWarning_keepsALibraryFrameWithItsOverlay() = withHost(photos = 1, renderPreview = false) { host, services ->
        val path = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
        IosAssetIdentityRegistry.put(path, "fast-asset")
        // Without the file there is no Source to replace the Library frame.
        IosSourceStager.deleteQuietly(path)
        host.installPhotoKitFastPathForTests { _, _ -> ImageBitmap(33, 31) }
        host.bindImportFocusForTests(path)
        pumpUntil { host.previewIdentityForTests().libraryDerivativePath == path }

        host.onMemoryWarning()

        val shown = host.previewIdentityForTests()
        assertEquals(path, shown.libraryDerivativePath)
        assertEquals(path, shown.previewSourcePath)
        assertTrue(shown.overlayPresent)
    }

    @Test
    fun memoryWarning_withoutAPhoto_orAfterDispose_doesNothing() = withHost(photos = 0) { host, services ->
        host.onMemoryWarning()
        withContext(Dispatchers.Default) { delay(100) }
        assertEquals(0, sourceDecodes(), "launch screen")
        assertNull(host.previewIdentityForTests().previewSourcePath)
        assertEquals(LaunchScreenUiState.Launch, services.session.launchScreenUiStateFlow.value.uiState)

        host.dispose()
        host.onMemoryWarning()
        withContext(Dispatchers.Default) { delay(100) }
        assertEquals(0, sourceDecodes(), "disposed")
        assertNull(host.previewIdentityForTests().previewSourcePath)
    }

    @Test
    fun importFocus_doesNotWaitForPhotoKit() = withHost(photos = 1, renderPreview = false) { host, services ->
        val path = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
        IosAssetIdentityRegistry.put(path, "slow-asset")
        val asked = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        host.installPhotoKitFastPathForTests { _, _ ->
            asked.complete(Unit)
            release.await()
            ImageBitmap(33, 31)
        }

        host.bindImportFocusForTests(path)

        assertTrue(asked.isCompleted, "PhotoKit still runs beside ImageIO")
        val shown = host.previewIdentityForTests()
        assertEquals(path, shown.previewSourcePath)
        assertTrue(shown.overlayPresent, "the Source is painted while PhotoKit is still working")
        release.complete(Unit)
        withContext(Dispatchers.Default) { delay(50) }
        assertNull(host.previewIdentityForTests().libraryDerivativePath, "a Library frame after the Source is dropped")
    }

    @Test
    fun importFocus_showsPhotoKitFirst_whenItIsFirst() = withHost(photos = 1, renderPreview = false) { host, services ->
        val path = assertNotNull(services.session.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
        IosAssetIdentityRegistry.put(path, "fast-asset")
        // Without the file there is no Source to win.
        IosSourceStager.deleteQuietly(path)
        host.installPhotoKitFastPathForTests { _, _ -> ImageBitmap(33, 31) }

        host.bindImportFocusForTests(path)
        pumpUntil { host.previewIdentityForTests().libraryDerivativePath == path }

        val shown = host.previewIdentityForTests()
        assertEquals(33 to 31, shown.libraryDerivativeSize)
        assertTrue(shown.overlayPresent, "never a photo without its overlay")
    }

    @Test
    fun newBucket_decodesTheShownPhotoAgain_theSameOneDoesNot() = withHost(photos = 1) { host, _ ->
        awaitLive(host)
        val decodes = sourceDecodes()

        host.commitPreviewBucket(host.previewBucketForBench())
        assertEquals(decodes, sourceDecodes())

        host.commitPreviewBucket(1920)
        pumpUntil { sourceDecodes() == decodes + 1 }
        assertEquals(decodes + 1, sourceDecodes())
        assertTrue(host.previewIdentityForTests().overlayPresent)
    }

    private fun sourceDecodes(): Int = IosDecodePurposeProbe.snapshotForTests().sourcePlaceholder

    private suspend fun awaitLive(host: IosProductRootHost) {
        pumpUntil { host.previewIdentityForTests().overlayPresent }
        assertTrue(host.previewIdentityForTests().overlayPresent)
    }

    private suspend fun pumpUntil(predicate: () -> Boolean) {
        val deadline = TimeSource.Monotonic.markNow() + 10.seconds
        while (!predicate() && deadline.hasNotPassedNow()) {
            withContext(Dispatchers.Default) { delay(5) }
        }
    }

    private fun withHost(
        photos: Int,
        renderPreview: Boolean = true,
        block: suspend (IosProductRootHost, IosAppServices) -> Unit,
    ) = runTest(mainDispatcher.scheduler) {
        val id = NSUUID().UUIDString()
        val waterMarkRepo = WaterMarkRepository(
            dataStore = createWaterMarkDataStore(name = "fast_wm_$id"),
            defaultTextProvider = { "EasyWatermark" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val userConfigRepo = UserConfigRepository(createUserConfigDataStore(name = "fast_uc_$id"))
        val session = WatermarkSessionViewModel(waterMarkRepo, userConfigRepo, exportPipeline = NoExport)
        val store = ViewModelStore().apply { put("fast-$id", session) }
        val services = IosAppServices(
            waterMarkRepo = waterMarkRepo,
            userConfigRepo = userConfigRepo,
            configBridge = IosWatermarkConfigBridge(waterMarkRepo),
            userConfigBridge = IosUserConfigBridge(userConfigRepo),
            session = session,
        )
        val host = IosProductRootHost(
            onPickPhoto = {},
            onPickIcon = {},
            onShare = { _, _ -> },
            onSaveToPhotos = { _, _, onComplete -> onComplete(true, null) },
            services = services,
        )
        val staged = mutableListOf<String>()
        try {
            IosDecodePurposeProbe.resetForTests()
            if (photos > 0) {
                host.deliverPickedPhotosBatch(
                    images = List(photos) { solidPng(Color(0xFF203040 + it * 0x20)) },
                    renderPreview = renderPreview,
                    pickGeneration = IosPickGenerationGate.nextPhotoGeneration(),
                )
            }
            staged += session.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value }
            block(host, services)
        } finally {
            host.installPhotoKitFastPathForTests(null)
            host.dispose()
            store.clear()
            staged.forEach(IosSourceStager::deleteQuietly)
        }
    }

    private object NoExport : ExportPipelinePort {
        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome =
            error("not used")
    }

    private fun solidPng(color: Color): ByteArray {
        val bitmap = ImageBitmap(64, 48)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(64f, 48f)) { drawRect(color) }
        return IosWatermarkRenderer.encodePng(bitmap)
    }
}
