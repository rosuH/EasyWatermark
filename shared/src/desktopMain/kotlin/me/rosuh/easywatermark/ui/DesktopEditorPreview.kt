package me.rosuh.easywatermark.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.toUiProjection
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.WatermarkFontAccess
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.DesktopImageDecoder
import me.rosuh.easywatermark.render.DesktopPreviewRaster
import me.rosuh.easywatermark.render.DesktopWatermarkTextRenderer
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.OverlayPreviewPolicy
import me.rosuh.easywatermark.render.PreviewImageRepository
import me.rosuh.easywatermark.render.PreviewKey
import me.rosuh.easywatermark.render.PreviewPurpose
import me.rosuh.easywatermark.render.PreviewSourceReuseProbe
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget
import me.rosuh.easywatermark.render.RasteredWatermarkCell
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.ui.editor.EditorDockPlacement
import me.rosuh.easywatermark.ui.editor.EditorShellKind
import me.rosuh.easywatermark.ui.editor.EditorTitleBarInsets
import me.rosuh.easywatermark.ui.editor.editorLayoutSpec
import me.rosuh.easywatermark.ui.kit.content.EwmStageMetrics
import me.rosuh.easywatermark.ui.theme.EwmDensity
import me.rosuh.easywatermark.ui.theme.EwmSize
import java.io.File
import kotlin.math.roundToInt

/** What the editor preview shows: a photo and the overlay made for it, always replaced together. */
data class DesktopPreviewLayers(
    val path: String,
    val photo: ImageBitmap,
    val overlay: OverlayCell,
)

/**
 * The live preview of the Desktop editor (ADR-0033): keeps [layers] in step with the Session's current
 * photo, its offset and the watermark config.
 *
 * [refresh] compares what the Session holds with what was painted last, so it may be called from
 * everywhere and paints once per change. What is in memory (a decoded photo, a finished cell) is on
 * screen when the call returns; the rest is painted off the main thread, one paint at a time and the
 * newest request next. Each paint uses the config it was asked for with.
 *
 * It owns the photos it decodes and closes them itself ([closeUnusedPhotos]). [decodePhoto] must return a
 * new bitmap each time, and a composable that draws the photo must take it from [layersOnScreen].
 *
 * Main thread only. [scope] must run on it and ends with the window.
 */
class DesktopEditorPreview(
    private val session: WatermarkSessionViewModel,
    private val fontAccess: WatermarkFontAccess,
    private val scope: CoroutineScope,
    private val decodePhoto: (path: String, maxEdgePx: Int) -> ImageBitmap = { path, maxEdgePx ->
        DesktopPreviewRaster.decodeSourcePlaceholder(File(path).readBytes(), maxEdgePx)
    },
) {
    /** Everything a paint depends on, taken from the Session when it was asked for. */
    private data class Request(
        val path: String,
        val maxEdgePx: Int,
        val config: WaterMark,
        val offsetX: Float,
        val offsetY: Float,
    ) {
        val photoKey get() = PreviewKey(path, maxEdgePx, PreviewPurpose.SourcePlaceholder)
    }

    private class Ticket(val number: Int, val request: Request, val photoSize: IntSize)

    /** What to show now. To draw it, use [layersOnScreen]. */
    var layers by mutableStateOf<DesktopPreviewLayers?>(null)
        private set

    /** The text being typed, painted but never stored (ADR-0043-D7); null when nobody types. */
    var textDraft: String? = null
        set(value) {
            if (field == value) return
            field = value
            refresh()
        }

    private val photos = PreviewImageRepository<ImageBitmap>(
        ownerScope = scope,
        approxBytes = { PreviewImageRepository.approxImageBitmapBytes(it) },
        onReleased = { key, photo ->
            releasedPhotos += ReleasedPhoto(key, photo)
            closeUnusedPhotos()
        },
    )

    private class ReleasedPhoto(val key: PreviewKey, val photo: ImageBitmap)

    /** Photos the repository no longer has and somebody still uses. */
    private val releasedPhotos = mutableListOf<ReleasedPhoto>()

    /** What each running paint has asked the repository for. */
    private val painting = mutableListOf<PreviewKey>()

    /** The photo of each [layersOnScreen] in the composition. */
    private val composed = mutableListOf<ImageBitmap>()

    private val icons = WatermarkIconCache<ImageBitmap>()

    /** A decode cannot be stopped: one that nobody needs any more may run beside the one on demand. */
    private val decodes = Semaphore(2)

    /** Held while a neighbour is decoded, also by a warm-up that a switch has ended (ADR-0030). */
    private val warmDecode = Mutex()

    /** The last family resolved, so that a paint in the same font does not leave the main thread. */
    private var font: Pair<WatermarkFontRef, FontFamily> = WatermarkFontRef.Default to FontFamily.Default

    private var pane = IntSize.Zero
    private var maxEdgePx = 0
    private var wanted: Request? = null
    private var issued = 0
    private var shown = 0
    private var paints = newQueue()
    private var warmed: Pair<PreviewKey, List<MediaRef>>? = null
    private var warmUp: Job? = null

    init {
        useMaxEdge(DesktopPreviewRaster.PREVIEW_MAX_EDGE_PX)
        // Catches what does not come through this class, such as an edit that is stored first.
        scope.launch { session.launchScreenUiStateFlow.collect { refresh() } }
    }

    /** Applies [change]; a live edit whose cell is in memory is on screen in the same frame. */
    fun applyConfig(change: WatermarkConfigChange) {
        session.applyConfig(change)
        refresh()
    }

    /** Makes [photo] current. The photo before it leaves the screen now. */
    fun select(photo: MediaRef) {
        session.selectImage(photo)
        refresh()
    }

    /** Stores where a single watermark was dropped on [photo] and paints it there. */
    fun commitOffset(photo: MediaRef, offsetX: Float, offsetY: Float) {
        val current = currentPhoto()?.takeIf { it.uri == photo } ?: return
        val live = layers?.takeIf { it.path == photo.value } ?: return
        session.applyOffset(current.copy(offsetX = offsetX, offsetY = offsetY))
        layers = live.copy(overlay = live.overlay.withOffset(offsetX, offsetY))
        refresh()
    }

    /**
     * The size of the preview in pixels: as laid out, or, before the editor is on screen, as
     * [desktopPreviewPaneSize] expects it, so that the first photo is decoded once.
     */
    fun setPaneSize(size: IntSize) {
        if (size.width <= 0 || size.height <= 0 || size == pane) return
        pane = size
        // By the pane alone, not the photo's fit in it: photos of another shape would change the size
        // on every switch, and each change decodes again.
        val next = DesktopPreviewRaster.maxEdgeForPaint(
            isDraft = false,
            committedBucketPx = DesktopPreviewRaster.committedMaxEdgePx(size.width, size.height),
        )
        if (next == maxEdgePx) return
        useMaxEdge(next)
        refresh()
    }

    /**
     * [layers] for a composable that draws them. The photo stays open until the composition that shows it
     * has been replaced: the drawing keeps its bitmap until then, whatever [layers] says meanwhile.
     */
    @Composable
    fun layersOnScreen(): DesktopPreviewLayers? {
        val shown = layers
        val photo = shown?.photo
        DisposableEffect(photo) {
            if (photo != null) composed += photo
            onDispose {
                if (photo != null) composed.remove(photo)
                closeUnusedPhotos()
            }
        }
        return shown
    }

    /** The cell a gesture shows before its result is committed. */
    suspend fun gestureCell(config: WaterMark): RasteredWatermarkCell {
        val photo = checkNotNull(layers) { "No photo under the gesture" }.photo
        check(config.markMode != WatermarkMode.Image || config.iconUri.value.isNotBlank()) { "Image mode has no sticker cell" }
        PreviewSourceReuseProbe.recordCompose()
        val icon = icon(config)
        val family = fontFamily(config)
        return withContext(Dispatchers.Default) {
            CommonWatermarkPipeline.composeCellRaster(
                imageWidth = photo.width,
                config = config,
                env = DesktopWatermarkTextRenderer.textRasterEnv(),
                icon = icon,
                fontFamily = family,
            )
        }
    }

    /** The sticker of [config], decoded at most once; null without one. Throws when its file is missing. */
    suspend fun icon(config: WaterMark): ImageBitmap? {
        if (!config.hasIcon()) return null
        iconInMemory(config)?.let { return it }
        return withContext(Dispatchers.IO) {
            icons.decoded(config.iconUri, WatermarkIconCache.ICON_MAX_EDGE_PX) {
                val file = File(config.iconUri.value)
                require(file.isFile) { "Image-mode preview icon is missing: ${config.iconUri.value}" }
                PreviewSourceReuseProbe.recordIconDecode()
                DesktopImageDecoder.decodeThumbnail(file, WatermarkIconCache.ICON_MAX_EDGE_PX)
            }
        }
    }

    fun close() {
        paints.close()
        wanted = null
        layers = null
        photos.closeFromOwner()
        closeUnusedPhotos()
        icons.invalidate()
    }

    /** Paints what the Session holds now, unless that is painted or being painted already. */
    fun refresh() {
        val photo = currentPhoto()
        val path = photo?.uri?.value
        if (photo == null || path.isNullOrBlank()) {
            if (wanted != null || layers != null) startOver(null)
            return
        }
        val request = Request(
            path = path,
            maxEdgePx = maxEdgePx,
            config = session.launchScreenUiStateFlow.value.waterMark.withPreviewTextDraft(textDraft),
            offsetX = photo.offsetX,
            offsetY = photo.offsetY,
        )
        if (request == wanted) {
            // On screen already, but photos may have been added or removed around it.
            if (warmed?.first == request.photoKey) warmNeighbors(request.photoKey)
            return
        }
        if (request.photoKey != wanted?.photoKey) startOver(request)
        wanted = request
        val ticket = Ticket(++issued, request, IntSize(photo.width, photo.height))
        val source = photos.peekCached(request.photoKey)
        val overlay = source?.let { overlayInMemory(request, it.width) }
        if (source != null && overlay != null) {
            publish(ticket, source, overlay)
        } else {
            paints.submit(ticket)
        }
    }

    /** Another photo (or size) from here on: nothing of the one before may be painted or waited for. */
    private fun startOver(next: Request?) {
        if (layers?.path != next?.path) {
            layers = null
            closeUnusedPhotos()
        }
        wanted = null
        warmed = null
        paints.close()
        paints = newQueue()
        photos.setFocusFromOwner(next?.photoKey)
    }

    private fun newQueue() = DraftRenderConflator<Ticket>(scope, ::paint)

    private suspend fun paint(ticket: Ticket) {
        val request = ticket.request
        painting += request.photoKey
        try {
            coroutineScope {
                val source = async { photo(request) }
                // The width the photo will have is known from its header: no need to wait for the pixels.
                val width = DesktopImageDecoder.sizeWithin(ticket.photoSize.width, ticket.photoSize.height, request.maxEdgePx).width
                val early = if (width > 1) async { overlay(request, width) } else null
                val decoded = source.await()
                val overlay = if (decoded.width == width) early?.await() else null
                publish(ticket, decoded, overlay ?: overlay(request, decoded.width))
            }
        } catch (e: Exception) {
            // A missing file, sticker or font: what is on screen stays, and the same request may be tried again.
            if (wanted === request) wanted = null
            throw e
        } finally {
            painting -= request.photoKey
            closeUnusedPhotos()
        }
    }

    /**
     * Closes every photo that the repository has let go of and nobody can reach any more. The garbage
     * collector would do it too, but it does not see the 10 MiB behind each one and rarely runs while
     * the user only browses.
     *
     * A photo is still in use while it is in [layers], while it is composed ([layersOnScreen]), and while
     * a paint for its key runs: [PreviewImageRepository.load] may be about to hand it over. The last
     * recorded frame needs nothing: Skia counts the pixels it draws. The size can be read after
     * closing (Skiko keeps it), and a wheel handler of the preview does that with the first photo it saw.
     */
    private fun closeUnusedPhotos() {
        releasedPhotos.removeAll { released ->
            val photo = released.photo
            val inUse = photo === layers?.photo || composed.any { it === photo } || released.key in painting
            if (!inUse) photo.asSkiaBitmap().close()
            !inUse
        }
    }

    private suspend fun decode(path: String, maxEdgePx: Int): ImageBitmap {
        var decoded: ImageBitmap? = null
        try {
            return withContext(Dispatchers.IO) { decodePhoto(path, maxEdgePx).also { decoded = it } }
        } catch (e: CancellationException) {
            // The window has closed: the repository will not hear of this photo.
            decoded?.asSkiaBitmap()?.close()
            throw e
        }
    }

    private suspend fun photo(request: Request): ImageBitmap {
        suspend fun load() = photos.load(request.photoKey) {
            decodes.withPermit {
                if (wanted?.photoKey != request.photoKey) return@withPermit null
                decode(request.path, request.maxEdgePx)
            }
        }
        // Null also when the decode was skipped because the user was elsewhere, and has come back since.
        return load() ?: load() ?: error("Could not decode ${request.path}")
    }

    private suspend fun overlay(request: Request, photoWidth: Int): OverlayCell {
        PreviewSourceReuseProbe.recordCompose()
        return renderOverlayCell(
            config = request.config,
            imageWidth = photoWidth,
            offsetX = request.offsetX,
            offsetY = request.offsetY,
            env = DesktopWatermarkTextRenderer.textRasterEnv(),
            icon = icon(request.config),
            fontFamily = fontFamily(request.config),
        )
    }

    private fun overlayInMemory(request: Request, photoWidth: Int): OverlayCell? {
        val config = request.config
        val icon = if (config.hasIcon()) iconInMemory(config) ?: return null else null
        val family = if (config.hasText()) font.takeIf { it.first == config.fontRef }?.second ?: return null else null
        return cachedOverlayCell(
            config = config,
            imageWidth = photoWidth,
            offsetX = request.offsetX,
            offsetY = request.offsetY,
            env = DesktopWatermarkTextRenderer.textRasterEnv(),
            icon = icon,
            fontFamily = family,
        )
    }

    private fun publish(ticket: Ticket, photo: ImageBitmap, overlay: OverlayCell) {
        val latest = wanted ?: return
        val request = ticket.request
        if (ticket.number < shown || request.photoKey != latest.photoKey) return
        val fits = OverlayPreviewPolicy.canPublishLivePhoto(
            selectedPath = latest.path,
            photoPath = request.path,
            photoWidth = photo.width,
            cellReadyForWidth = overlay.builtForWidth,
            isTextMode = request.config.markMode == WatermarkMode.Text,
        )
        if (!fits) return
        shown = ticket.number
        layers = DesktopPreviewLayers(request.path, photo, overlay.placedAs(latest))
        closeUnusedPhotos()
        warmNeighbors(request.photoKey)
        logPublish(request)
    }

    /** A paint that was overtaken shows an older style; it must not move the watermark back. */
    private fun OverlayCell.placedAs(latest: Request): OverlayCell = when {
        renderedConfig == latest.config && tileMode != WatermarkTileMode.CLAMP -> this
        tileMode == WatermarkTileMode.CLAMP -> withOffset(latest.offsetX, latest.offsetY)
        else -> withOffset(latest.config.repeatOffsetX, latest.config.repeatOffsetY)
    }

    /** Decodes the photos next to the one on screen, once for each photo, size and batch. */
    private fun warmNeighbors(focus: PreviewKey) {
        val batch = session.launchScreenUiStateFlow.value.selectedImageList
        val around = focus to batch.map { it.uri }
        if (around == warmed) return
        warmed = around
        warmUp?.cancel()
        warmUp = scope.launch {
            // Wait here for the last decode of the warm-up before this one. Inside the repository, a click
            // on the waiting photo would join the wait instead of decoding it.
            warmDecode.withLock { }
            photos.warmNeighbors(
                focus = focus,
                photos = batch.map { it.toUiProjection() },
                isStillFocus = { wanted?.photoKey == focus },
            ) { photo ->
                warmDecode.withLock {
                    if (wanted?.photoKey != focus) return@withLock null
                    decode(photo.uri.value, focus.pixelBucket)
                }
            }
        }
    }

    private fun useMaxEdge(edge: Int) {
        maxEdgePx = edge
        photos.applyWorkingSetCapsFromOwner(
            PreviewWorkingSetBudget.caps(longEdgePx = edge, physicalMemoryBytes = 8L shl 30),
        )
    }

    private fun currentPhoto(): ImageInfo? {
        val launch = session.launchScreenUiStateFlow.value
        return launch.curImageInfo ?: launch.selectedImageList.firstOrNull()
    }

    private fun WaterMark.hasIcon() = markMode == WatermarkMode.Image && iconUri.value.isNotBlank()

    private fun WaterMark.hasText() = markMode == WatermarkMode.Text && text.isNotBlank()

    private fun iconInMemory(config: WaterMark): ImageBitmap? =
        icons.cached(config.iconUri, WatermarkIconCache.ICON_MAX_EDGE_PX)

    private suspend fun fontFamily(config: WaterMark): FontFamily? {
        if (!config.hasText()) return null
        font.takeIf { it.first == config.fontRef }?.let { return it.second }
        return when (val resolution = fontAccess.resolve(config.fontRef)) {
            is FontResolution.Success -> resolution.family.also { font = config.fontRef to it }
            is FontResolution.Failure -> error(resolution.reason)
        }
    }

    private fun logPublish(request: Request) {
        if (!PreviewSourceReuseProbe.enabled) return
        val counts = PreviewSourceReuseProbe.snapshot()
        val line = """{"event":"publish","isDraft":false,"path":"${request.path}","sourceDecodes":${counts.sourceDecodes},"composes":${counts.composes},"iconDecodes":${counts.iconDecodes},"maxEdge":${request.maxEdgePx}}"""
        println("PREVIEW_REUSE_PROBE $line")
        System.getProperty("ewm.preview.probeLog")?.trim()?.takeIf { it.isNotEmpty() }?.let { path ->
            runCatching { File(path).apply { parentFile?.mkdirs() }.appendText(line + "\n") }
        }
    }
}

/**
 * The size in pixels that [EditorScreen] will give its preview in a window whose content is [window]
 * large, at rest: no panel or list open over the dock. Off by a hairline at most, which only matters
 * next to a step of [DesktopPreviewRaster.committedMaxEdgePx]; the photo is then decoded once more.
 */
fun desktopPreviewPaneSize(window: DpSize, density: Float, titleBar: EditorTitleBarInsets): IntSize {
    val spec = editorLayoutSpec(window.width.value, window.height.value)
    val sizes = EwmSize.Default
    val pad = EwmStageMetrics.pad(EwmDensity.Pointer, short = spec.dock == EditorDockPlacement.Floating || spec.shell == EditorShellKind.Rail)
    val topBar = titleBar.toolbarTop + sizes.barPointer
    val (width, height) = when (spec.shell) {
        EditorShellKind.Rail -> window.width - sizes.filmstripPointer - sizes.inspectorS to window.height - titleBar.top
        EditorShellKind.Inspector ->
            window.width - (spec.inspectorWidth?.width ?: 0.dp) to window.height - topBar - sizes.filmstripPointer
        EditorShellKind.Dock -> window.width to window.height - topBar - sizes.barPointer -
            if (spec.dock == EditorDockPlacement.Floating) 0.dp else sizes.filmstripPointer + sizes.dockPanel
    }
    return IntSize(((width - pad * 2).value * density).roundToInt(), ((height - pad * 2).value * density).roundToInt())
}

/** What the preview slot shows for [selected]: its live layers, its thumbnail while they are made, or nothing. */
fun desktopPreviewChrome(layers: DesktopPreviewLayers?, selected: MediaRef?): OverlayPreviewChrome =
    OverlayPreviewPolicy.decide(
        selectedPath = selected?.value,
        photoPath = layers?.path,
        photoWidth = layers?.photo?.width,
        cellReadyForWidth = layers?.overlay?.builtForWidth,
        hasThumb = !selected?.value.isNullOrBlank(),
        // The mode the overlay was made for: right after a switch the config is already in the other one.
        isTextMode = layers?.overlay?.renderedConfig?.markMode == WatermarkMode.Text,
    )
