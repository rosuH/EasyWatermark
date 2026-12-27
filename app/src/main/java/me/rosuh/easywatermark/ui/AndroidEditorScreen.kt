package me.rosuh.easywatermark.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.skydoves.compose.stability.runtime.TraceRecomposition
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.font.AndroidWatermarkFontAccess
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.render.AndroidCommonRaster
import me.rosuh.easywatermark.render.AndroidPreviewWorkingSet
import me.rosuh.easywatermark.render.PreviewImageRepository
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.render.OverlayPreviewPolicy
import me.rosuh.easywatermark.render.PreviewKey
import me.rosuh.easywatermark.render.PreviewPurpose
import me.rosuh.easywatermark.render.PreviewResolutionPolicy
import me.rosuh.easywatermark.render.PreviewSourceReuseProbe
import me.rosuh.easywatermark.render.PreviewWorkingSetBudget
import me.rosuh.easywatermark.render.WatermarkIconCache
import me.rosuh.easywatermark.render.neighborIndices
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.editor_stage_preview
import me.rosuh.easywatermark.ui.DraftRenderConflator
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.OverlayCell
import me.rosuh.easywatermark.ui.cachedOverlayCell
import me.rosuh.easywatermark.ui.renderOverlayCell
import me.rosuh.easywatermark.ui.withOffset
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.image.ProductAsyncImage
import me.rosuh.easywatermark.ui.image.ProductThumb
import me.rosuh.easywatermark.ui.theme.currentMotionPolicy
import me.rosuh.easywatermark.ui.theme.motionDurationMs
import me.rosuh.easywatermark.utils.bitmap.bitmapMemoryBytes
import me.rosuh.easywatermark.utils.bitmap.decodePreviewSourceBypassingCache
import me.rosuh.easywatermark.utils.bitmap.decodeSampledBitmapFromResourceSync
import me.rosuh.easywatermark.utils.bitmap.maxSampledFrameBytes
import me.rosuh.easywatermark.utils.ktx.obtainTileMode
import me.rosuh.easywatermark.utils.ktx.toUri
import org.jetbrains.compose.resources.stringResource
import java.io.ByteArrayOutputStream
import kotlin.math.min

/**
 * Android host for shared [me.rosuh.easywatermark.ui.EditorScreen].
 * Named AndroidEditorScreen (file AndroidEditorScreen.kt) to avoid JVM clash with shared EditorScreenKt.
 * Supplies resources, Coil thumbnails, Color/Icon edges, and [WaterMarkCanvas] preview.
 *
 * Accepts immutable [ImageInfoUi] for filmstrip/preview (P0). Session still applies offsets via
 * [ImageInfo] at the host boundary.
 */
@Composable
fun AndroidEditorScreen(
    imageList: List<ImageInfoUi>,
    waterMark: WaterMark,
    onBack: () -> Unit,
    onOffsetChanged: (ImageInfo) -> Unit,
    modifier: Modifier = Modifier,
    selectedImage: ImageInfoUi? = null,
    onImageSelected: (ImageInfoUi) -> Unit = {},
    onWaterMrkChange: (WatermarkConfigChange) -> Unit = {},
    onIconPicked: (Uri) -> Unit = {},
    onApplyBuiltInPng: (String, ByteArray) -> Unit = { _, _ -> },
    stickers: List<me.rosuh.easywatermark.data.model.Sticker> = emptyList(),
    onApplySticker: (me.rosuh.easywatermark.data.model.Sticker) -> Unit = {},
    onDeleteSticker: (me.rosuh.easywatermark.data.model.Sticker) -> Unit = {},
    onAddMoreImages: () -> Unit = { },
    onShowSaveDialog: () -> Unit = { },
    onGoAboutScreen: () -> Unit = { },
    onClearWatermark: () -> Unit = {},
    templates: List<Template> = emptyList(),
    onUseTemplate: (Template) -> Unit = {},
    onAddTemplate: (String) -> Unit = {},
    onUpdateTemplate: (Template) -> Unit = {},
    onDeleteTemplate: (Template) -> Unit = {},
    onTemplateSheetVisibilityChange: (Boolean) -> Unit = {},
    onUpdateUriFailed: (SecurityException) -> Unit = { },
    /** Store-capture hook. Phone bottom chrome tab (0 Content / 1 Style / 2 Layout). */
    forcedBottomTab: Int = 0,
    /** Store-capture hook. Option index inside [forcedBottomTab]. */
    forcedOptionIndex: Int = 0,
    /** Store-capture hook. Bump to open the template sheet. */
    openTemplateSheetRequest: Int = 0,
    onDeleteStickers: ((List<me.rosuh.easywatermark.data.model.Sticker>) -> Unit)? = null,
    onReloadStickers: () -> Unit = {},
    /** UI refresh phase 6: the export of the new editors (EditorScreen `export`). */
    export: me.rosuh.easywatermark.ui.export.EditorExportBinding? = null,
) {
    val editorScope = rememberCoroutineScope()
    val previewImages = remember {
        PreviewImageRepository<Bitmap>(
            ownerScope = editorScope,
            approxBytes = { bmp: Bitmap -> bmp.allocationByteCount.toLong() },
        )
    }
    val iconCache = remember { WatermarkIconCache<Bitmap>() }
    val context = LocalContext.current
    val fontAccess = remember(context) { AndroidWatermarkFontAccess.shared(context) }
    val fontSession = remember(fontAccess, editorScope) {
        FontPanelSession(
            access = fontAccess,
            scope = editorScope,
            applySelection = { _, ref, styles ->
                onWaterMrkChange(WatermarkConfigChange.FontSelection(ref, styles))
                true
            },
            systemListRestricted = fontAccess.systemListRestricted,
        )
    }
    LaunchedEffect(waterMark.fontRef, waterMark.text) {
        fontSession.syncFromConfig(waterMark.fontRef, waterMark.text)
        fontSession.refreshCurrent(waterMark.fontRef)
    }
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { treeUri: Uri? ->
        if (treeUri == null) return@rememberLauncherForActivityResult
        val generation = fontSession.beginImport()
        editorScope.launch {
            fontSession.runImport(generation) {
                fontAccess.importTree(treeUri) {
                    !fontSession.importStillCurrent(generation)
                }
            }
        }
    }
    // The sticker panels import through the system Photo Picker: one image, no permission.
    val stickerPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(onIconPicked) }
    DisposableEffect(previewImages) {
        AndroidPreviewWorkingSet.attach(previewImages)
        onDispose {
            AndroidPreviewWorkingSet.detach(previewImages)
            previewImages.closeFromOwner()
            iconCache.invalidate()
        }
    }
    // I1: host feeds window size in Dp → pure EditorLayoutClass (no Android types in commonMain).
    // Measured without the keyboard (the product root leaves the editor route unpadded): focusing a
    // field must not turn the window Short / CompactShort, which would take the focused field out of
    // composition and close the keyboard. The editor is laid out above the keyboard (`imePadding`).
    BoxWithConstraints(modifier = modifier) {
        val layoutClass = remember(maxWidth, maxHeight) {
            editorLayoutClass(maxWidth.value, maxHeight.value)
        }
        EditorScreen(
            imageList = imageList,
            waterMark = waterMark,
            selectedImage = selectedImage,
            templates = templates,
            preview = { previewModifier ->
                val sel = selectedImage ?: imageList.firstOrNull()
                if (sel != null) {
                    WaterMarkCanvas(
                        modifier = previewModifier,
                        // ADR-0043-D7: the phone typing draft, preview only.
                        waterMark = waterMark.withPreviewTextDraft(LocalEditorPreviewTextDraft.current),
                        selectedImage = sel,
                        imageList = imageList,
                        previewImages = previewImages,
                        iconCache = iconCache,
                        onOffsetChanged = onOffsetChanged,
                        onUpdateUriFailed = onUpdateUriFailed,
                        fontAccess = fontAccess,
                    )
                }
            },
            // ProductThumb → MediaStore Fetcher (not bare content Uri).
            thumbnail = { imageInfo, contentDescription, thumbnailModifier ->
                EditorFilmstripThumb(
                    imageInfo = imageInfo,
                    contentDescription = contentDescription,
                    modifier = thumbnailModifier,
                )
            },
            onBack = onBack,
            onAddMoreImages = onAddMoreImages,
            onShowSaveDialog = onShowSaveDialog,
            export = export,
            onGoAboutScreen = onGoAboutScreen,
            onClearWatermark = onClearWatermark,
            onImageSelected = onImageSelected,
            // F2: typed WatermarkConfigChange from shared controls; no FuncType+Any / from().
            // Every edit goes straight to the Session, which shows it in this frame and conflates only the
            // writes: a queue here would let an edit of another kind replace a waiting one.
            onConfigChange = onWaterMrkChange,
            fontPanelState = fontSession.state,
            onFontPanelEvent = { event ->
                when (event) {
                    FontPanelEvent.ImportFolder -> importLauncher.launch(null)
                    else -> fontSession.onEvent(event)
                }
            },
            onUseTemplate = onUseTemplate,
            onAddTemplate = onAddTemplate,
            onUpdateTemplate = onUpdateTemplate,
            onDeleteTemplate = onDeleteTemplate,
            modifier = Modifier.fillMaxSize().imePadding(),
            layoutClass = layoutClass,
            onTemplateSheetVisibilityChange = onTemplateSheetVisibilityChange,
            forcedBottomTab = forcedBottomTab,
            forcedOptionIndex = forcedOptionIndex,
            openTemplateSheetRequest = openTemplateSheetRequest,
            overlayBackHandler = { enabled, onDismissOverlay ->
                androidx.activity.compose.BackHandler(enabled = enabled, onBack = onDismissOverlay)
            },
            stickers = EditorStickerBinding(
                stickers = stickers,
                onApplyBuiltIn = { builtIn, bitmap -> onApplyBuiltInPng(builtIn.storageKey, bitmap.toPngBytes()) },
                onApplyUser = onApplySticker,
                onImport = {
                    stickerPickerLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                onDelete = onDeleteStickers ?: { targets -> targets.forEach(onDeleteSticker) },
                onReload = onReloadStickers,
            ),
        )
    }
}

/**
 * Filmstrip cell via product Coil path. MediaStore Fetcher on Android.
 */
@TraceRecomposition(tag = "editor-filmstrip", threshold = 2)
@Composable
private fun EditorFilmstripThumb(
    imageInfo: ImageInfoUi,
    contentDescription: String?,
    modifier: Modifier = Modifier,
) {
    ProductAsyncImage(
        thumb = ProductThumb(
            ref = imageInfo.uri,
            maxEdgePx = ProductThumb.UI_THUMB_MAX_EDGE,
        ),
        contentDescription = contentDescription,
        contentScale = ContentScale.Crop,
        modifier = modifier.background(
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
        ),
    )
}

/** The first live preview's fade-in. No design-system token covers it: kept as shipped. */
private const val FirstPreviewRevealMs = 450

private fun WaterMark.previewFingerprint(): String = buildString {
    append(markMode)
    append('|').append(text)
    append('|').append(textColor)
    append('|').append(alpha)
    append('|').append(degree)
    append('|').append(hGap)
    append('|').append(vGap)
    append('|').append(textSize)
    append('|').append(textStyle)
    append('|').append(textTypeface)
    append('|').append(tileMode)
    append('|').append(iconUri.value)
    append('|').append(fontRef.fingerprint())
    append('|').append(repeatOffsetX).append('|').append(repeatOffsetY)
}

/**
 * The live layers of one photo. A new selection gets new ones, so that the previous photo is gone in the
 * same frame (hard cut).
 */
private class PreviewLayers(val path: String) {
    var photo by mutableStateOf<ImageBitmap?>(null)

    /** The last finished cell; stays while the cell of a newer edit is being rastered. */
    var overlay by mutableStateOf<OverlayCell?>(null)

    /** The paint token [overlay] is up to date with: an older paint that ends later changes nothing. */
    var paintedToken = 0
}

/**
 * Android editor preview: wait chrome (filmstrip thumb / empty) or atomic
 * photo + overlay cell. Never paints Source or a baked [AndroidCommonRaster.composeToBitmap]
 * frame in this slot. Path change drops the previous live layers immediately; a photo and cell that are
 * in memory follow in the same frame, and so do edits that need no new cell (opacity, offset, tile mode).
 * CLAMP drag updates overlay offset only.
 */
@TraceRecomposition(tag = "editor-preview", threshold = 2)
@Composable
private fun WaterMarkCanvas(
    modifier: Modifier = Modifier,
    waterMark: WaterMark,
    selectedImage: ImageInfoUi,
    imageList: List<ImageInfoUi>,
    previewImages: PreviewImageRepository<Bitmap>,
    iconCache: WatermarkIconCache<Bitmap>,
    onOffsetChanged: (info: ImageInfo) -> Unit,
    onUpdateUriFailed: (SecurityException) -> Unit = { },
    fontAccess: AndroidWatermarkFontAccess,
) {
    val context = LocalContext.current
    BoxWithConstraints(modifier) {
        val cw = constraints.maxWidth
        val ch = constraints.maxHeight
        val selectedUri = selectedImage.uri.value
        val isTextMode = waterMark.markMode == WatermarkMode.Text
        val wmFp = remember(waterMark) { waterMark.previewFingerprint() }
        val bucket = PreviewResolutionPolicy.committedMaxEdgePx(cw, ch)

        val sourceKey = PreviewKey(selectedUri, bucket, PreviewPurpose.SourcePlaceholder)
        val env = remember(context) { AndroidCommonRaster.textRasterEnv(context) }

        var offsetX by remember(selectedUri, selectedImage.offsetX) { mutableStateOf(selectedImage.offsetX) }
        var offsetY by remember(selectedUri, selectedImage.offsetY) { mutableStateOf(selectedImage.offsetY) }

        val layers = remember(selectedUri) {
            PreviewLayers(selectedUri).apply { photo = previewImages.peekCached(sourceKey)?.asImageBitmap() }
        }
        var paintToken by remember { mutableIntStateOf(0) }
        val memoryOverlay = remember(layers.photo, waterMark, offsetX, offsetY) {
            val photoWidth = layers.photo?.width ?: return@remember null
            val family = when (waterMark.markMode) {
                WatermarkMode.Text -> (fontAccess.resolved(waterMark.fontRef) ?: return@remember null).family
                WatermarkMode.Image -> null
            }
            val icon = when {
                isTextMode || waterMark.iconUri.value.isBlank() -> null
                else -> iconCache.cached(waterMark.iconUri, WatermarkIconCache.ICON_MAX_EDGE_PX) ?: return@remember null
            }
            cachedOverlayCell(waterMark, photoWidth, offsetX, offsetY, env, icon?.asImageBitmap(), family)
        }
        SideEffect {
            if (memoryOverlay != null) {
                layers.overlay = memoryOverlay
                layers.paintedToken = paintToken
            }
        }
        val shownOverlay = memoryOverlay ?: layers.overlay

        // The pump outlives the composition that started it.
        val currentLayers by rememberUpdatedState(layers)
        val currentBucket by rememberUpdatedState(bucket)
        val currentImageList by rememberUpdatedState(imageList)

        val scope = rememberCoroutineScope()

        data class AndroidPreviewPaint(
            val uri: String,
            val image: ImageInfoUi,
            val wm: WaterMark,
            val ox: Float,
            val oy: Float,
            val canvasW: Int,
            val canvasH: Int,
            val pixelBucket: Int,
            val isDraft: Boolean,
            val token: Int,
        )

        val paintHandler = remember {
            mutableStateOf<suspend (AndroidPreviewPaint) -> Unit>({ _ -> })
        }
        val paintConflator = remember {
            DraftRenderConflator<AndroidPreviewPaint>(scope) { req ->
                paintHandler.value(req)
            }
        }
        DisposableEffect(paintConflator) {
            onDispose { paintConflator.close() }
        }

        fun decodeAndroidIcon(wm: WaterMark): Bitmap? {
            if (wm.markMode != WatermarkMode.Image) return null
            if (wm.iconUri.value.isBlank()) return null
            return iconCache.decoded(wm.iconUri, WatermarkIconCache.ICON_MAX_EDGE_PX) {
                PreviewSourceReuseProbe.recordIconDecode()
                decodeSampledBitmapFromResourceSync(
                    context.contentResolver,
                    wm.iconUri.toUri(),
                    WatermarkIconCache.ICON_MAX_EDGE_PX,
                    WatermarkIconCache.ICON_MAX_EDGE_PX,
                ).data?.bitmap ?: error("Image-mode icon decode failed")
            }
        }

        /** The family and the icon [wm] is drawn with; throws when the chosen one cannot be read. */
        suspend fun loadInk(wm: WaterMark): Pair<FontFamily?, ImageBitmap?> = withContext(Dispatchers.Default) {
            when {
                wm.markMode == WatermarkMode.Image -> null to decodeAndroidIcon(wm)?.asImageBitmap()
                wm.text.isBlank() -> null to null
                else -> when (val resolution = fontAccess.resolve(wm.fontRef)) {
                    is FontResolution.Success -> resolution.family to null
                    is FontResolution.Failure -> error(resolution.reason)
                }
            }
        }

        /** Publishes also when a newer edit is waiting already, so that a drag shows every finished cell. */
        fun publishLiveLayers(req: AndroidPreviewPaint, photo: Bitmap, cell: OverlayCell) {
            val target = currentLayers
            if (target.path != req.uri || currentBucket != req.pixelBucket) return
            val samePhoto = target.photo?.asAndroidBitmap() === photo
            if (samePhoto && req.token <= target.paintedToken) return
            if (
                !OverlayPreviewPolicy.canPublishLivePhoto(
                    selectedPath = target.path,
                    photoPath = req.uri,
                    photoWidth = photo.width,
                    cellReadyForWidth = cell.builtForWidth,
                    isTextMode = req.wm.markMode == WatermarkMode.Text,
                )
            ) {
                return
            }
            if (!samePhoto) target.photo = photo.asImageBitmap()
            target.overlay = cell
            target.paintedToken = req.token
        }

        fun submitCommittedOverlayPaint(ox: Float, oy: Float) {
            if (cw <= 0 || ch <= 0) return
            paintToken += 1
            paintConflator.submit(
                AndroidPreviewPaint(
                    uri = selectedUri,
                    image = selectedImage,
                    wm = waterMark,
                    ox = ox,
                    oy = oy,
                    canvasW = cw,
                    canvasH = ch,
                    pixelBucket = bucket,
                    isDraft = false,
                    token = paintToken,
                ),
            )
        }

        val bitmapMemory = remember(context) { bitmapMemoryBytes(context) }
        paintHandler.value = paint@{ req ->
            if (req.canvasW <= 0 || req.canvasH <= 0) return@paint
            if (req.token != paintToken) return@paint
            AndroidPreviewWorkingSet.focusPath = req.uri
            previewImages.applyWorkingSetCapsFromOwner(
                PreviewWorkingSetBudget.caps(
                    longEdgePx = req.pixelBucket,
                    physicalMemoryBytes = bitmapMemory,
                ),
            )
            val base = try {
                previewImages.load(PreviewKey(req.uri, req.pixelBucket, PreviewPurpose.SourcePlaceholder)) {
                    decodeAndroidSource(context, req.image, req.canvasW, req.canvasH)
                }
            } catch (se: SecurityException) {
                withContext(Dispatchers.Main.immediate) { onUpdateUriFailed(se) }
                null
            }
            if (base == null || base.isRecycled) return@paint
            // Edited or switched while the photo loaded: the waiting request has the settings to raster.
            if (req.token != paintToken) return@paint
            val cell = try {
                val (family, icon) = loadInk(req.wm)
                PreviewSourceReuseProbe.recordCompose()
                renderOverlayCell(req.wm, base.width, req.ox, req.oy, env, icon, family)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                if (req.token == paintToken) currentLayers.overlay = null
                return@paint
            }
            publishLiveLayers(req, base, cell)
            if (PreviewSourceReuseProbe.enabled) {
                val snap = PreviewSourceReuseProbe.snapshot()
                val line =
                    "event=publish isDraft=${req.isDraft} path=${req.uri} " +
                        "sourceDecodes=${snap.sourceDecodes} composes=${snap.composes} " +
                        "opens=${snap.contentResolverOpens}"
                android.util.Log.i("PreviewSourceReuse", line)
                runCatching {
                    context.filesDir.resolve("preview-source-reuse-probe.jsonl")
                        .appendText(
                            """{"event":"publish","isDraft":${req.isDraft},"sourceDecodes":${snap.sourceDecodes},"composes":${snap.composes},"opens":${snap.contentResolverOpens}}""" +
                                "\n",
                        )
                }
            }
        }

        LaunchedEffect(selectedUri, cw, ch, wmFp, bucket) {
            if (cw <= 0 || ch <= 0) return@LaunchedEffect
            // Same-path style ticks keep last LiveLayers until the new cell publishes.
            // remember(selectedUri) already drops the previous photo on path change.
            previewImages.setFocusFromOwner(sourceKey)
            paintToken += 1
            paintConflator.submit(
                AndroidPreviewPaint(
                    uri = selectedUri,
                    image = selectedImage,
                    wm = waterMark,
                    ox = offsetX,
                    oy = offsetY,
                    canvasW = cw,
                    canvasH = ch,
                    pixelBucket = bucket,
                    isDraft = false,
                    token = paintToken,
                ),
            )
        }

        val chrome = OverlayPreviewPolicy.decide(
            selectedPath = selectedUri,
            photoPath = layers.path.takeIf { layers.photo != null },
            photoWidth = layers.photo?.width,
            cellReadyForWidth = shownOverlay?.builtForWidth,
            hasThumb = selectedUri.isNotBlank(),
            isTextMode = isTextMode,
        )
        val live = chrome == OverlayPreviewChrome.LiveLayers
        val photo = if (live) layers.photo else null
        val liveOverlay = if (live) shownOverlay else null

        // The first live layers of this editor fade in, once, whatever is painted or selected meanwhile.
        val firstRevealMs = motionDurationMs(currentMotionPolicy(), FirstPreviewRevealMs)
        val firstReveal = remember { Animatable(if (firstRevealMs > 0) 0f else 1f) }
        LaunchedEffect(live) {
            if (live && firstReveal.value < 1f && !firstReveal.isRunning) {
                scope.launch { firstReveal.animateTo(1f, tween(firstRevealMs, easing = FastOutSlowInEasing)) }
            }
        }

        val lifecycleOwner = LocalLifecycleOwner.current
        val neighbors = remember(imageList, selectedUri) {
            neighborIndices(imageList.indexOfFirst { it.uri.value == selectedUri }, imageList.size)
                .map { imageList[it].uri }
        }
        LaunchedEffect(live, selectedUri, bucket, neighbors) {
            if (!live) return@LaunchedEffect
            // Again on return from the background, where a memory trim dropped the neighbours.
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                prefetchAndroidNeighbors(
                    focusUri = selectedUri,
                    imageList = currentImageList,
                    canvasW = cw,
                    canvasH = ch,
                    bucket = bucket,
                    previewImages = previewImages,
                    context = context,
                    isStillFocus = { currentLayers.path == selectedUri && currentBucket == bucket },
                )
            }
        }
        LiveOverlayPreview(
            chrome = chrome,
            photo = photo,
            overlay = liveOverlay,
            waitThumb = if (chrome == OverlayPreviewChrome.WaitThumb) {
                { thumbMod ->
                    ProductAsyncImage(
                        thumb = ProductThumb(
                            ref = selectedImage.uri,
                            maxEdgePx = ProductThumb.UI_THUMB_MAX_EDGE,
                        ),
                        contentDescription = stringResource(Res.string.editor_stage_preview),
                        contentScale = ContentScale.Fit,
                        modifier = thumbMod,
                        // Main preview, not a thumbnail surface: stays a hard cut.
                        fadeIn = false,
                    )
                }
            } else {
                null
            },
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = if (live) firstReveal.value else 1f },
            onOffsetCommit = { x, y ->
                offsetX = x; offsetY = y
                onOffsetChanged(selectedImage.copy(offsetX = x, offsetY = y).toImageInfo())
                layers.overlay = layers.overlay?.withOffset(x, y)
                submitCommittedOverlayPaint(x, y)
            },
            renderGestureCell = null,
            renderGestureCellRaster = { config ->
                val (family, icon) = loadInk(config)
                withContext(Dispatchers.Default) {
                    AndroidCommonRaster.composeCellRaster(context, config, photo!!.width, icon?.asAndroidBitmap(), family)
                }
            },
        )
    }
}

private suspend fun prefetchAndroidNeighbors(
    focusUri: String,
    imageList: List<ImageInfoUi>,
    canvasW: Int,
    canvasH: Int,
    bucket: Int,
    previewImages: PreviewImageRepository<Bitmap>,
    context: Context,
    isStillFocus: () -> Boolean,
) = previewImages.warmNeighbors(
    focus = PreviewKey(focusUri, bucket, PreviewPurpose.SourcePlaceholder),
    photos = imageList,
    isStillFocus = isStillFocus,
    estimatedBytes = { photo -> maxSampledFrameBytes(photo.width, photo.height, canvasW, canvasH) },
) { photo -> decodeAndroidSource(context, photo, canvasW, canvasH) }

/** Hops to IO itself: the repository runs decoders on its owner's dispatcher (Main). */
private suspend fun decodeAndroidSource(
    context: Context,
    image: ImageInfoUi,
    canvasW: Int,
    canvasH: Int,
): Bitmap? = withContext(Dispatchers.IO) {
    decodePreviewSourceBypassingCache(context.contentResolver, image.uri.toUri(), canvasW, canvasH).data?.bitmap
}

private fun ImageBitmap.toPngBytes(): ByteArray {
    val out = ByteArrayOutputStream()
    asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, out)
    return out.toByteArray()
}
