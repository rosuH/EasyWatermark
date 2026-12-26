package me.rosuh.easywatermark.uitest

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.ProductVersion
import me.rosuh.easywatermark.data.model.ExportedMedia
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Sticker
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.data.model.WatermarkMode
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.domain.WatermarkConfigEditor
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontResolution
import me.rosuh.easywatermark.font.FontStyleCapability
import me.rosuh.easywatermark.font.WatermarkFontAccess
import me.rosuh.easywatermark.render.CommonWatermarkPipeline
import me.rosuh.easywatermark.render.TextRasterEnv
import me.rosuh.easywatermark.session.ExportFailure
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.MediaLibraryPort
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.action_pick
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_continue
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_denied
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_settings
import me.rosuh.easywatermark.shared.generated.resources.tips_ios_library_read_upsell_title
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.FontPanelSession
import me.rosuh.easywatermark.ui.GalleryDialogShell
import me.rosuh.easywatermark.ui.Image as GalleryImage
import me.rosuh.easywatermark.ui.LaunchScreen
import me.rosuh.easywatermark.ui.ProductShellHost
import me.rosuh.easywatermark.ui.ProductShellNav
import me.rosuh.easywatermark.ui.RecoveryScreen
import me.rosuh.easywatermark.ui.about.AboutScreen
import me.rosuh.easywatermark.ui.about.OpenSourceOverlayHost
import me.rosuh.easywatermark.ui.editor.tools.sticker.BuiltInSticker
import me.rosuh.easywatermark.ui.editor.tools.sticker.EditorStickerBinding
import me.rosuh.easywatermark.ui.clampPreviewOffsetDrag
import androidx.compose.ui.platform.testTag
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.inputs.EwmButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonSize
import me.rosuh.easywatermark.ui.kit.inputs.EwmButtonVariant
import me.rosuh.easywatermark.ui.kit.overlays.EwmDialog
import me.rosuh.easywatermark.ui.rememberEwmLayerComposed
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.save.ExportRecoveryUiState
import me.rosuh.easywatermark.ui.export.EditorExportAction
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportItem
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.kit.content.EwmExportItemState
import me.rosuh.easywatermark.ui.save.ExportFailureUserKind
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmColorMode
import me.rosuh.easywatermark.ui.theme.EwmScreenTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.theme.ProvideMotionPolicy
import me.rosuh.easywatermark.ui.theme.SystemChromeController
import org.jetbrains.compose.resources.stringResource

/**
 * In-memory L1 product tree: [ProductShellHost] + [LaunchScreen] / [EditorScreen] /
 * [AboutScreen]; export is the new editors' own (phase 6: the Sheet, the inspector page), bound like the hosts.
 *
 * The editor is the product's: the phone shell (tool tabs, dock, typing state; UI refresh phase 4)
 * on Compact / Medium, the five-group inspector shell (phase 5) on Expanded and wider. The
 * sticker panels and groups read [L1Session.stickers] through an
 * [EditorStickerBinding] as the hosts do.
 *
 * Watermark config is the real [WaterMarkRepository] + [WatermarkConfigEditor] over
 * [InMemoryPreferencesDataStore]. UI and test assertions read [repo.waterMark].
 * Templates stay an in-memory list. Default composition is compact (390×844)
 * so stacked chrome tags stay addressable; callers pass a larger [Modifier]
 * under a density-1 Skiko host (`runSkikoComposeUiTest`) to exercise
 * [editorLayoutClass]. Preview is a real [CommonWatermarkPipeline]
 * compose over a solid fixture (no platform decode).
 */
internal class L1Session {
    var route by mutableStateOf(ProductShellNav.Route.Launch)
    var aboutReturn by mutableStateOf(ProductShellNav.Route.Launch)
    val repo = WaterMarkRepository(
        dataStore = InMemoryPreferencesDataStore(),
        defaultTextProvider = { WaterMark.default.text },
        tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
    )
    val editor = WatermarkConfigEditor(repo)
    /**
     * v2 [StandardTestDispatcher] does not run [rememberCoroutineScope] jobs
     * during [androidx.compose.ui.test.ComposeUiTest.waitUntil] / [androidx.compose.ui.test.ComposeUiTest.awaitIdle].
     * Unconfined starts the collect/apply until the first suspend; our in-memory
     * store does not hop, so the repo flow updates before the click returns.
     */
    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    /**
     * Snapshot of [repo.waterMark] (collected on [repoScope]). Tests and the
     * editor read this — not a locally applied copy.
     */
    var waterMark by mutableStateOf(WaterMark.default)
        private set
    var repoWaterMarkBound: Boolean = false
        private set

    init {
        repoScope.launch {
            repo.waterMark.collect { next ->
                waterMark = next
                repoWaterMarkBound = true
            }
        }
    }

    /**
     * The product's [FontPanelSession] over [L1FontAccess], applying a pick as the hosts do: one
     * [WatermarkConfigChange.FontSelection] into the real repo.
     */
    val fontPanel = FontPanelSession(
        access = L1FontAccess(),
        scope = repoScope,
        applySelection = { _, ref, styles ->
            applyChange(WatermarkConfigChange.FontSelection(ref, styles))
            true
        },
    )

    var images by mutableStateOf(emptyList<ImageInfoUi>())
    var selected by mutableStateOf<ImageInfoUi?>(null)
    var templates by mutableStateOf(emptyList<Template>())
    var showSave by mutableStateOf(false)
    var showGallery by mutableStateOf(false)
    var showRecovery by mutableStateOf(false)
    var showLibraryReadUpsell by mutableStateOf(false)
    var preferInAppGallery by mutableStateOf(false)
    var followWallpaperOn by mutableStateOf(false)
    var showBounds by mutableStateOf(false)
    var showOpenSource by mutableStateOf(false)
    var holdExport by mutableStateOf(false)
    var exportCancelled by mutableStateOf(false)
    var libraryReadDenied by mutableStateOf(false)
    var openGalleryClicks by mutableStateOf(0)
    var shareClicks by mutableStateOf(0)
    var recoveryClosed by mutableStateOf(false)
    var lastOpenSourceLink by mutableStateOf<String?>(null)
    var lastAboutLink by mutableStateOf<String?>(null)

    /** The user's own stickers, newest first (the hosts' catalog order). */
    var stickers by mutableStateOf(emptyList<Sticker>())
    var stickerImports by mutableStateOf(0)
    private var nextStickerId = 1

    /**
     * Host-style back: About returns to [aboutReturn]; Editor back leaves to Launch
     * and drops the selection (Session [AppIntent.NavigateBack]).
     */
    fun navigateBackLikeHost() {
        when (route) {
            ProductShellNav.Route.About -> route = aboutReturn
            ProductShellNav.Route.Editor -> {
                route = ProductShellNav.Route.Launch
                images = emptyList()
                selected = null
            }
            ProductShellNav.Route.Launch -> Unit
        }
    }
    var exportRecovery by mutableStateOf(
        ExportRecoveryUi.fromJob(
            isSaving = false,
            isFinished = false,
            successCount = 0,
            failureCount = 0,
            processedCount = 0,
            totalCount = 0,
        ),
    )
    var outputPrefs by mutableStateOf(UserPreferences.DEFAULT)
    val exportPort = RecordingExportPort()
    val mediaLibrary = EmptyMediaLibraryPort()
    val fixtureImage = ImageInfoUi(
        uri = MediaRef("mem://l1-fixture"),
        width = 64,
        height = 48,
    )
    val extraImage = ImageInfoUi(
        uri = MediaRef("mem://l1-more"),
        width = 64,
        height = 48,
    )
    /** The image the fake system picker hands back for a sticker import. */
    val importedIcon = MediaRef("mem://l1-icon")
    val galleryImages = listOf(
        GalleryImage(id = 1, uri = MediaRef("mem://gal-1"), name = "a.jpg", size = 1, date = 0),
        GalleryImage(id = 2, uri = MediaRef("mem://gal-2"), name = "b.jpg", size = 1, date = 0),
    )
    private var nextTemplateId = 1

    fun seamFeedImage() {
        images = listOf(fixtureImage)
        selected = fixtureImage
        route = ProductShellNav.Route.Editor
    }

    /** Share-in seam: preload a selection. Not ACTION_SEND. */
    fun shareInSelection(items: List<ImageInfoUi> = listOf(fixtureImage)) {
        images = items
        selected = items.firstOrNull()
        route = ProductShellNav.Route.Editor
    }

    fun onLaunchPick() {
        when {
            libraryReadDenied -> showLibraryReadUpsell = true
            preferInAppGallery -> showGallery = true
            else -> seamFeedImage()
        }
    }

    fun addMoreImage() {
        if (images.none { it.uri == extraImage.uri }) {
            images = images + extraImage
        }
    }

    fun updateSelectedOffset(offsetX: Float, offsetY: Float) {
        val current = selected ?: return
        val next = current.copy(offsetX = offsetX, offsetY = offsetY)
        images = images.map { if (it.uri == current.uri) next else it }
        selected = next
    }

    fun beginHeldExport() {
        exportCancelled = false
        exportRecovery = ExportRecoveryUi.fromJob(
            isSaving = true,
            isFinished = false,
            successCount = 0,
            failureCount = 0,
            processedCount = 0,
            totalCount = 1,
        )
    }

    fun cancelHeldExport() {
        exportCancelled = true
        exportRecovery = ExportRecoveryUi.fromJob(
            isSaving = false,
            isFinished = true,
            successCount = 0,
            failureCount = 0,
            processedCount = 0,
            totalCount = 1,
        )
    }

    fun commitGallerySelection(picked: List<GalleryImage>) {
        if (picked.isEmpty()) return
        val next = picked.map { ImageInfoUi(uri = it.uri, width = 64, height = 48) }
        images = next
        selected = next.first()
        route = ProductShellNav.Route.Editor
    }

    fun applyChange(change: WatermarkConfigChange) {
        repoScope.launch {
            when (change) {
                is WatermarkConfigChange.Text -> editor.updateText(change.text)
                is WatermarkConfigChange.Icon -> editor.updateIcon(change.icon)
                is WatermarkConfigChange.MarkMode -> editor.updateMarkMode(change.mode)
                is WatermarkConfigChange.Color -> editor.updateTextColor(change.color)
                is WatermarkConfigChange.AlphaPercent -> editor.updateAlpha(change.percent)
                is WatermarkConfigChange.Transform -> editor.updateTransform(change.size, change.degree, change.repeatOffsetX, change.repeatOffsetY)
                is WatermarkConfigChange.Degree -> editor.updateDegree(change.degree)
                is WatermarkConfigChange.TextSize -> editor.updateTextSize(change.size)
                is WatermarkConfigChange.Typeface -> editor.updateTextTypeface(change.typeface)
                is WatermarkConfigChange.FontSelection -> editor.updateFontSelection(change.ref, change.supportedStyles)
                is WatermarkConfigChange.TextStyle -> editor.updateTextStyle(change.style)
                is WatermarkConfigChange.TileMode -> editor.updateTileMode(change.tileMode)
                is WatermarkConfigChange.HorizontalGap -> editor.updateHorizon(change.gap)
                is WatermarkConfigChange.VerticalGap -> editor.updateVertical(change.gap)
            }
        }
    }

    /**
     * The hosts' import: the system picker's image (here always [importedIcon]) joins the library
     * first and is applied.
     */
    fun importSticker() {
        stickerImports += 1
        stickers = listOf(Sticker("l1-sticker-${nextStickerId++}", importedIcon)) + stickers
        applyChange(WatermarkConfigChange.Icon(importedIcon))
    }

    fun applyBuiltInSticker(sticker: BuiltInSticker) {
        applyChange(WatermarkConfigChange.Icon(MediaRef("mem://l1/icon-builtin-${sticker.storageKey}.png")))
    }

    fun deleteStickers(targets: List<Sticker>) {
        val ids = targets.map { it.id }.toSet()
        val appliedGone = targets.any { it.icon == waterMark.iconUri }
        stickers = stickers.filterNot { it.id in ids }
        if (appliedGone) clearIcon()
    }

    /** What the hosts' "no sticker" does: the icon goes, the mode stays. */
    fun clearIcon() {
        repoScope.launch { repo.updateIcon(MediaRef.Empty) }
    }

    fun addTemplate(content: String) {
        templates = templates + Template(
            id = nextTemplateId++,
            content = content,
            creationDate = null,
            lastModifiedDate = null,
        )
    }

    fun updateTemplate(template: Template) {
        templates = templates.map { if (it.id == template.id) template else it }
    }

    fun deleteTemplate(template: Template) {
        templates = templates.filter { it.id != template.id }
    }

    fun useTemplate(template: Template) {
        applyChange(WatermarkConfigChange.Text(template.content.orEmpty()))
    }

    fun exportSelected() {
        val item = (selected ?: images.firstOrNull())?.toImageInfo() ?: return
        val outcome = runBlocking {
            exportPort.exportOne(item, waterMark, outputPrefs)
        }
        exportRecovery = if (outcome.isSuccess()) {
            ExportRecoveryUi.fromJob(
                isSaving = false,
                isFinished = true,
                successCount = 1,
                failureCount = 0,
                processedCount = 1,
                totalCount = 1,
            )
        } else {
            ExportRecoveryUi.fromJob(
                isSaving = false,
                isFinished = true,
                successCount = 0,
                failureCount = 1,
                processedCount = 1,
                totalCount = 1,
            )
        }
    }
}

internal class RecordingExportPort : ExportPipelinePort {
    var calls: Int = 0
        private set
    var failNext: Boolean = false

    /** What the last [exportOne] call received: the item, the watermark and the output prefs. */
    var lastItem: ImageInfo? = null
        private set
    var lastConfig: WaterMark? = null
        private set
    var lastPrefs: UserPreferences? = null
        private set

    override suspend fun exportOne(
        imageInfo: ImageInfo,
        config: WaterMark,
        prefs: UserPreferences,
    ): ExportOutcome {
        calls += 1
        lastItem = imageInfo
        lastConfig = config
        lastPrefs = prefs
        if (failNext) {
            failNext = false
            return ExportOutcome.failure(ExportFailure.Io(message = "L1 injected failure"))
        }
        return ExportOutcome.success(
            ExportedMedia(
                ref = MediaRef("mem://l1-exported"),
                width = imageInfo.width,
                height = imageInfo.height,
                format = prefs.outputFormat,
                byteCount = 128L,
            ),
        )
    }
}

/** Phone fixture from [me.rosuh.easywatermark.ui.EditorLayoutClassTest] — fits the Skiko 768-tall host. */
internal val L1CompactWidthDp = 360f
internal val L1CompactHeightDp = 640f

/** Expanded floor (ADR-0026). 800×600 fits the 1024×768 px host at harness density 1. */
internal val L1ExpandedWidthDp = 800f
internal val L1ExpandedHeightDp = 600f

internal fun composeL1Preview(mark: WaterMark): ImageBitmap {
    val bg = ImageBitmap(320, 240, ImageBitmapConfig.Argb8888)
    CanvasDrawScope().draw(
        density = Density(1f),
        layoutDirection = LayoutDirection.Ltr,
        canvas = Canvas(bg),
        size = Size(320f, 240f),
    ) { drawRect(Color(0xFF2A4A6B)) }
    val icon = if (mark.markMode == WatermarkMode.Image) {
        val cell = ImageBitmap(32, 32, ImageBitmapConfig.Argb8888)
        CanvasDrawScope().draw(
            density = Density(1f),
            layoutDirection = LayoutDirection.Ltr,
            canvas = Canvas(cell),
            size = Size(32f, 32f),
        ) { drawRect(Color(0xFFFFFFFF)) }
        cell
    } else {
        null
    }
    return CommonWatermarkPipeline.compose(
        background = bg,
        config = mark,
        env = TextRasterEnv(
            fontFamilyResolver = createFontFamilyResolver(),
            density = Density(1f),
        ),
        icon = icon,
    )
}

/** Same unused-library shape as Session tests; L1 gallery uses [L1Session.galleryImages]. */
internal class EmptyMediaLibraryPort : MediaLibraryPort {
    override suspend fun listImages(): List<me.rosuh.easywatermark.ui.Image> = emptyList()
    override suspend fun enrichPickerRefs(
        refs: List<MediaRef>,
    ): List<me.rosuh.easywatermark.ui.Image> = emptyList()
}

/**
 * Two system fonts the fake platform lists ([L1FontAccess.Serif], [L1FontAccess.Mono]); both resolve
 * with every weight. No imported fonts.
 */
internal class L1FontAccess : WatermarkFontAccess {
    override suspend fun listSystemFonts(): List<FontEntry> = listOf(
        FontEntry(Serif, "L1 Serif"),
        FontEntry(Mono, "L1 Mono"),
    )

    override suspend fun listImportedFonts(): List<FontEntry> = emptyList()

    override suspend fun resolve(ref: WatermarkFontRef): FontResolution = when (ref) {
        WatermarkFontRef.Default -> FontResolution.Success(FontFamily.Default, FontStyleCapability.All, "System default")
        Serif -> FontResolution.Success(FontFamily.Serif, FontStyleCapability.All, "L1 Serif")
        Mono -> FontResolution.Success(FontFamily.Monospace, FontStyleCapability.All, "L1 Mono")
        else -> FontResolution.Failure("unavailable", ref)
    }

    override fun recoverOrphans() = Unit

    companion object {
        val Serif = WatermarkFontRef.System("l1", "Serif")
        val Mono = WatermarkFontRef.System("l1", "Mono")
    }
}

@Composable
internal fun L1ProductTree(
    session: L1Session,
    modifier: Modifier = Modifier.size(L1CompactWidthDp.dp, L1CompactHeightDp.dp),
    motionPolicy: MotionPolicy = MotionPolicy.Off,
    /** System appearance the screens resolve against (ADR-0042-D3). */
    systemIsDark: Boolean = true,
    chromeController: SystemChromeController = remember { SystemChromeController() },
) {
    val previewBitmap = remember(session.waterMark) { composeL1Preview(session.waterMark) }
    ProvideMotionPolicy(motionPolicy) {
        AppTheme(systemIsDark = systemIsDark, chromeController = chromeController) {
            BoxWithConstraints(modifier) {
                val layoutClass = editorLayoutClass(maxWidth.value, maxHeight.value)
                Box(Modifier.fillMaxSize()) {
                    ProductShellHost(
                        route = session.route,
                        aboutReturn = session.aboutReturn,
                        openSourceOpen = session.showOpenSource,
                    ) { page ->
                        when (page) {
                            ProductShellNav.Route.Launch -> LaunchScreen(
                                onPickImage = { session.onLaunchPick() },
                                onGoAbout = {
                                    session.aboutReturn = ProductShellNav.Route.Launch
                                    session.route = ProductShellNav.Route.About
                                },
                                startLogoAnimation = false,
                            )
                            ProductShellNav.Route.Editor -> L1Editor(
                                session = session,
                                previewBitmap = previewBitmap,
                                layoutClass = layoutClass,
                            )
                            ProductShellNav.Route.About -> L1About(session)
                        }
                    }
                    if (session.showGallery) {
                        L1Gallery(session, previewBitmap)
                    }
                    if (session.showRecovery) {
                        RecoveryScreen(
                            crashInfo = "L1 recovery fixture",
                            onCopy = {},
                            onSendEmail = {},
                            onTelegram = {},
                            onStore = {},
                            onCloseRecovery = {
                                session.showRecovery = false
                                session.recoveryClosed = true
                            },
                        )
                    }
                    OpenSourceOverlayHost(
                        visible = session.showOpenSource,
                        onBack = { session.showOpenSource = false },
                        onOpenLink = { session.lastOpenSourceLink = it },
                    )
                    if (rememberEwmLayerComposed(session.showLibraryReadUpsell)) {
                        // Mirrors IosProductRootHost: the explanation is dark like every screen.
                        val continuePick = {
                            session.showLibraryReadUpsell = false
                            session.seamFeedImage()
                        }
                        EwmScreenTheme(EwmColorMode.Dark) {
                        EwmDialog(
                            visible = session.showLibraryReadUpsell,
                            onDismissRequest = continuePick,
                            title = stringResource(Res.string.tips_ios_library_read_upsell_title),
                            text = stringResource(Res.string.tips_ios_library_read_upsell_denied),
                            icon = EwmIcons.Lock,
                            confirmButton = {
                                EwmButton(
                                    stringResource(Res.string.tips_ios_library_read_upsell_settings),
                                    onClick = { session.showLibraryReadUpsell = false },
                                    modifier = Modifier.testTag("iosLibraryReadUpsellConfirm"),
                                    variant = EwmButtonVariant.Primary,
                                    size = EwmButtonSize.Lg,
                                    fill = true,
                                )
                            },
                            dismissButton = {
                                EwmButton(
                                    stringResource(Res.string.tips_ios_library_read_upsell_continue),
                                    onClick = continuePick,
                                    modifier = Modifier.testTag("iosLibraryReadUpsellContinue"),
                                    variant = EwmButtonVariant.Secondary,
                                    size = EwmButtonSize.Lg,
                                    fill = true,
                                )
                            },
                        )
                        } // EwmScreenTheme
                    }
                }
            }
        }
    }
}

@Composable
private fun L1Editor(
    session: L1Session,
    previewBitmap: ImageBitmap,
    layoutClass: EditorLayoutClass,
) {
    EditorScreen(
        imageList = session.images,
        waterMark = session.waterMark,
        selectedImage = session.selected,
        templates = session.templates,
        preview = { previewModifier ->
            val selected = session.selected
            Image(
                bitmap = previewBitmap,
                contentDescription = "Watermark preview",
                contentScale = ContentScale.Fit,
                modifier = previewModifier
                    .fillMaxSize()
                    .clampPreviewOffsetDrag(
                        enabled = true,
                        selectionId = selected?.uri?.value.orEmpty(),
                        isClamp = session.waterMark.tileMode == WatermarkTileMode.CLAMP,
                        imageWidth = previewBitmap.width.toFloat(),
                        imageHeight = previewBitmap.height.toFloat(),
                        offsetX = selected?.offsetX ?: 0.5f,
                        offsetY = selected?.offsetY ?: 0.5f,
                        onOffsetCommit = { x, y -> session.updateSelectedOffset(x, y) },
                    ),
            )
        },
        thumbnail = { _, contentDescription, thumbModifier ->
            Image(
                bitmap = previewBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = thumbModifier.background(MaterialTheme.colorScheme.surfaceVariant),
            )
        },
        onBack = { session.route = ProductShellNav.Route.Launch },
        onAddMoreImages = { session.addMoreImage() },
        onShowSaveDialog = { session.showSave = true },
        export = l1ExportBinding(session, previewBitmap),
        onGoAboutScreen = {
            session.aboutReturn = ProductShellNav.Route.Editor
            session.route = ProductShellNav.Route.About
        },
        onImageSelected = { session.selected = it },
        onConfigChange = { session.applyChange(it) },
        onUseTemplate = { session.useTemplate(it) },
        onAddTemplate = { session.addTemplate(it) },
        onUpdateTemplate = { session.updateTemplate(it) },
        onDeleteTemplate = { session.deleteTemplate(it) },
        layoutClass = layoutClass,
        fontPanelState = session.fontPanel.state,
        onFontPanelEvent = { session.fontPanel.onEvent(it) },
        onClearWatermark = { session.clearIcon() },
        stickers = EditorStickerBinding(
            stickers = session.stickers,
            onApplyBuiltIn = { sticker, _ -> session.applyBuiltInSticker(sticker) },
            onApplyUser = { sticker -> session.applyChange(WatermarkConfigChange.Icon(sticker.icon)) },
            onImport = { session.importSticker() },
            onDelete = { session.deleteStickers(it) },
            onReload = {},
        ),
    )
}

@Composable
private fun L1About(session: L1Session) {
    AboutScreen(
        version = ProductVersion.NAME,
        rateUrl = "l1://rate",
        showBounds = session.showBounds,
        onToggleBounds = { session.showBounds = it },
        onOpenSource = { session.showOpenSource = true },
        onOpenLink = { session.lastAboutLink = it },
        onBack = { session.navigateBackLikeHost() },
        followWallpaper = session.followWallpaperOn,
        onToggleFollowWallpaper = { session.followWallpaperOn = it },
        preferInAppGallery = session.preferInAppGallery,
        onTogglePreferInAppGallery = { session.preferInAppGallery = it },
    )
}

@Composable
private fun L1Gallery(session: L1Session, previewBitmap: ImageBitmap) {
    GalleryDialogShell(
        images = session.galleryImages,
        title = stringResource(Res.string.action_pick),
        // Mirrors MainActivity (ADR-0042-D3 as amended): dark from Launch and from the editor alike.
        colorMode = EwmColorMode.Dark,
        onLoadImages = {},
        onDismiss = { picked ->
            session.showGallery = false
            session.commitGallerySelection(picked)
        },
        thumbnail = { _, contentDescription, thumbModifier ->
            Image(
                bitmap = previewBitmap,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = thumbModifier,
            )
        },
    )
}

/**
 * The export as the Desktop / Android hosts bind it (UI refresh phase 6: the phone shell's Sheet,
 * the inspector's export page): an album destination with Share and View in gallery after it.
 */
private fun l1ExportBinding(session: L1Session, previewBitmap: ImageBitmap): EditorExportBinding = EditorExportBinding(
    open = session.showSave,
    running = session.exportRecovery.isExporting,
    onDismiss = { if (!session.exportRecovery.isExporting) session.showSave = false },
    onCancel = { session.cancelHeldExport() },
) {
    val recovery: ExportRecoveryUiState = session.exportRecovery
    val start = { if (session.holdExport) session.beginHeldExport() else session.exportSelected() }
    EditorExportPanel(
        recovery = recovery,
        items = session.images.map { image ->
            val state = when {
                recovery.isExporting -> EwmExportItemState.Busy
                recovery.isAllSuccess -> EwmExportItemState.Done
                recovery.isFinished && recovery.failureCount > 0 -> EwmExportItemState.Failed
                else -> EwmExportItemState.Idle
            }
            EditorExportItem(
                key = image.uri.value,
                ref = image.uri,
                stem = image.uri.value.substringAfterLast('/').substringBeforeLast('.'),
                extension = ".jpg",
                widthPx = image.width,
                heightPx = image.height,
                state = state,
                failure = if (state == EwmExportItemState.Failed) ExportFailureUserKind.Io else null,
            )
        },
        format = session.outputPrefs.outputFormat,
        quality = session.outputPrefs.compressLevel,
        destination = EditorExportDestination.Album,
        onFormatChange = { format -> session.outputPrefs = session.outputPrefs.copy(outputFormat = format) },
        onQualityChange = { quality -> session.outputPrefs = session.outputPrefs.copy(compressLevel = quality) },
        onExport = start,
        onCancel = { session.cancelHeldExport() },
        onRetryFailed = { session.exportSelected() },
        share = EditorExportAction(recovery.canShare) { session.shareClicks += 1 },
        view = EditorExportAction(recovery.isFinished && recovery.hasAnySuccess) { session.openGalleryClicks += 1 },
        thumbnail = {
            Image(
                bitmap = previewBitmap,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        },
    )
}
