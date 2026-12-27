@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runSkikoComposeUiTest
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.JobState
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.Result
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkConfigRules
import me.rosuh.easywatermark.data.model.entity.Template
import me.rosuh.easywatermark.data.model.toUiProjection
import me.rosuh.easywatermark.ui.EditorMediaSlot
import me.rosuh.easywatermark.ui.EditorMediaSlotState
import me.rosuh.easywatermark.ui.EditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.LocalEditorPreviewTextDraft
import me.rosuh.easywatermark.ui.LocalEditorProgressiveSlotPresentation
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.editor.EditorTestTags
import me.rosuh.easywatermark.ui.editor.EditorTool
import me.rosuh.easywatermark.ui.editor.tools.content.TEXT_CONTENT_EDIT_FIELD_TAG
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.export.EditorExportBinding
import me.rosuh.easywatermark.ui.export.EditorExportDestination
import me.rosuh.easywatermark.ui.export.EditorExportPanel
import me.rosuh.easywatermark.ui.export.EditorExportTags
import me.rosuh.easywatermark.ui.export.editorExportItems
import me.rosuh.easywatermark.ui.save.ExportRecoveryUi
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * What one slider tick, one typed letter, one photo switch, one imported photo and one exported
 * photo recompose in the real editor shells ([EditorScreen], [CompositionCounter]). The host is as
 * unhelpful as a host may be: every pass gives the editor a new photo list and new callbacks, as a
 * host does that maps its Session on each pass and whose callbacks capture the watermark.
 */
class EditorRecompositionUiTest {
    private class Host(val size: DpSize) {
        var waterMark by mutableStateOf(WaterMark.default)
        val photos = List(12) { ImageInfo(MediaRef("/tmp/recompose-$it.jpg"), width = 4000, height = 3000) }
        var current by mutableStateOf(photos.first().uri)
        var slots by mutableStateOf<EditorMediaSlotState?>(null)
        var exportOpen by mutableStateOf(false)

        /** Photos exported so far by a running export, or null while none runs. */
        var exported by mutableStateOf<Int?>(null)
        val exporting by derivedStateOf { exported != null }

        /** What the preview slot was given (the gestures' config and the typed draft), per composition of its content. */
        val shown = mutableListOf<Pair<WaterMark?, String?>>()

        /** The photo the host's preview shows and the one the gestures are for, per composition of its content. */
        val photosShown = mutableListOf<Pair<String, String?>>()

        /** The watermark of the host pass whose callback ran: for each change sent, and for Back. */
        val sentFrom = mutableListOf<WaterMark>()
        var backFrom: WaterMark? = null

        /** How many photos were imported, or exported, when the callback that ran was made. */
        var pickedAt: Int? = null
        var cancelledAt: Int? = null

        fun apply(change: WatermarkConfigChange) {
            waterMark = when (change) {
                is WatermarkConfigChange.TextSize -> waterMark.copy(textSize = change.size)
                is WatermarkConfigChange.AlphaPercent -> waterMark.copy(alpha = WatermarkConfigRules.alphaPercentToByte(change.percent))
                is WatermarkConfigChange.Degree -> waterMark.copy(degree = change.degree)
                is WatermarkConfigChange.HorizontalGap -> waterMark.copy(hGap = change.gap)
                is WatermarkConfigChange.Text -> waterMark.copy(text = change.text)
                else -> error("not sent here: $change")
            }
        }
    }

    @Composable
    private fun Content(host: Host) {
        // Read here so that every lambda below captures a new value on each tick.
        val waterMark = host.waterMark
        val nothing = { check(waterMark.alpha >= 0) }
        CompositionLocalProvider(LocalEditorProgressiveSlotPresentation provides host.slots?.let { presentation(host, it) }) {
            EditorScreen(
                imageList = host.photos.map { it.toUiProjection() },
                waterMark = waterMark,
                selectedImage = host.photos.first { it.uri == host.current }.toUiProjection(),
                templates = Templates,
                // The font session shows its samples in the watermark's text.
                fontPanelState = FontPanelUiState(sampleText = waterMark.text),
                preview = { modifier ->
                    val interaction = LocalPreviewInteraction.current
                    val draft = LocalEditorPreviewTextDraft.current
                    val photo = host.current
                    SideEffect {
                        host.shown += interaction?.config to draft
                        host.photosShown += photo.value to interaction?.identity
                    }
                    Box(modifier)
                },
                thumbnail = { _, _, modifier -> Box(modifier) },
                onBack = { host.backFrom = waterMark },
                onAddMoreImages = { nothing() },
                onShowSaveDialog = { nothing() },
                onGoAboutScreen = { nothing() },
                onImageSelected = { nothing(); host.current = it.uri },
                onConfigChange = { host.sentFrom += waterMark; host.apply(it) },
                onUseTemplate = { nothing() },
                onAddTemplate = { nothing() },
                onUpdateTemplate = { nothing() },
                onDeleteTemplate = { nothing() },
                onTemplateSheetVisibilityChange = { nothing() },
                onClearWatermark = { nothing() },
                onRemoveCurrentPhoto = { nothing() },
                onRemovePhoto = { nothing() },
                layoutClass = editorLayoutClass(host.size.width.value, host.size.height.value),
                export = EditorExportBinding(
                    open = host.exportOpen,
                    running = host.exporting,
                    onDismiss = { nothing() },
                    onCancel = { nothing() },
                    panel = { exportPanel(host) },
                ),
            )
        }
    }

    private fun presentation(host: Host, state: EditorMediaSlotState) = EditorProgressiveSlotPresentation(
        state = state,
        importInProgress = state.slots.any { it is EditorMediaSlot.Pending },
        onSelectReady = { host.pickedAt = state.slots.count { it is EditorMediaSlot.Ready } },
        onRetry = {},
        onRemove = {},
        onPrioritize = {},
    )

    @Composable
    private fun exportPanel(host: Host): EditorExportPanel {
        val done = host.exported
        val images = host.photos.mapIndexed { i, photo ->
            photo.copy(
                jobState = when {
                    done == null || i > done -> JobState.Ready
                    i == done -> JobState.Ing
                    else -> JobState.Success(Result.success(photo.uri))
                },
            )
        }
        return EditorExportPanel(
            recovery = ExportRecoveryUi.fromJob(done != null, false, done ?: 0, 0, done ?: 0, totalCount = images.size),
            items = editorExportItems(images, running = done != null, finished = false),
            format = ImageFormat.JPEG,
            quality = 80,
            // Desktop's is a new object on every tick.
            destination = if (host.size == Phone) EditorExportDestination.Album else EditorExportDestination.Folder("/tmp/recompose") {},
            onFormatChange = {},
            onQualityChange = {},
            onExport = {},
            onCancel = { host.cancelledAt = done },
            onRetryFailed = {},
            thumbnail = { Box(Modifier.fillMaxSize()) },
        )
    }

    private fun run(size: DpSize, theme: KitTheme, block: ComposeUiTest.(Host) -> Unit) =
        runSkikoComposeUiTest(size = Size(size.width.value, size.height.value), density = Density(1f)) {
            val host = Host(size)
            setContent { KitTestHost(theme, size, MotionPolicy.Off) { Content(host) } }
            waitForIdle()
            block(host)
        }

    private fun runPhone(block: ComposeUiTest.(Host) -> Unit) = run(Phone, KitTheme.DarkTouch, block)
    private fun runInspector(block: ComposeUiTest.(Host) -> Unit) = run(InspectorPointerWindow, KitTheme.DarkPointer, block)

    /** Twenty one-step changes of the slider tagged [tag], each settled before the next. */
    private fun ComposeUiTest.sweep(host: Host, tag: String): CompositionCounts {
        host.shown.clear()
        val before = host.waterMark
        val counts = CompositionCounter.record { repeat(Ticks) { setSlider(tag, 90f - it) } }
        // Fewer passes, the same work: each tick reached the preview, from the callback of the pass before it.
        val reached = host.shown.map { it.first }.distinct()
        assertEquals(Ticks, reached.size, "$reached")
        assertEquals(host.waterMark, reached.last())
        assertEquals(listOf(before) + reached.dropLast(1), host.sentFrom)
        return counts
    }

    private fun ComposeUiTest.type(host: Host): CompositionCounts {
        host.shown.clear()
        return CompositionCounter.record {
            repeat(Letters) { typed ->
                tagged(TEXT_CONTENT_EDIT_FIELD_TAG).performSemanticsAction(SemanticsActions.SetText) { it(AnnotatedString(typedText(typed))) }
                waitForIdle()
            }
        }
    }

    private fun ComposeUiTest.click(tag: String) {
        tagged(tag).performSemanticsAction(SemanticsActions.OnClick) { it() }
        waitForIdle()
    }

    @Test
    fun phoneSliderTickRecomposesItsRowAndThePreview() = runPhone { host ->
        click(EditorTestTags.tool(EditorTool.Adjust))
        val counts = sweep(host, EditorTestTags.panelControl(EditorTool.Adjust, "opacity"))
        assertEquals(PhoneHostPass + "EditorPreviewSlot" + SliderRow + "EwmText", counts.drawn, "$counts")
        assertEquals(Ticks, counts["AdjustSliderControl"], "$counts")
    }

    @Test
    fun inspectorSliderTickRecomposesItsRowAndThePreview() = runInspector { host ->
        val counts = sweep(host, EditorTestTags.panelControl(EditorTool.Adjust, "opacity"))
        assertEquals(InspectorHostPass + "EditorPreviewSlot" + SliderRow + setOf("EwmValueField", "CommitField"), counts.drawn, "$counts")
        assertEquals(Ticks, counts["AdjustSliderControl"], "$counts")
    }

    /** The text is the dock's until Done: the host is not asked for anything. */
    @Test
    fun phoneTypedLetterRecomposesTheInputAndThePreview() = runPhone { host ->
        click(EditorTestTags.panelControl(EditorTool.Content, "text"))
        val counts = type(host)
        assertEquals(
            setOf("ReportModalLayer", "EditorPreviewSlot", "PhoneDock", "ContentTypingPanel.Input", "EwmTextField"),
            counts.drawn,
            "$counts",
        )
        assertEquals(0, counts["PhoneDock"], "only the dock's input slot: $counts")
        val typed = List(Letters) { typedText(it) }
        assertEquals(typed, host.shown.map { it.second }.distinct())
        assertEquals(typed, host.shown.map { it.first?.text }.distinct())
        assertEquals(emptyList(), host.sentFrom)
        click(EditorTestTags.TypingDone)
        assertEquals(typed.last(), host.waterMark.text)
    }

    /** The inspector's field writes each letter to the host's watermark. */
    @Test
    fun inspectorTypedLetterRecomposesTheFieldAndThePreview() = runInspector { host ->
        val counts = type(host)
        assertEquals(
            InspectorHostPass + setOf("EditorPreviewSlot", "EditorTypingCommit.Track", "InspectorWatermarkTextField", "EwmTextField"),
            counts.drawn,
            "$counts",
        )
        assertEquals(List(Letters) { typedText(it) }, host.shown.map { it.first?.text }.distinct())
    }

    @Test
    fun phonePhotoSwitchRecomposesTwoCells() = runPhone { host ->
        val switches = 4
        val counts = CompositionCounter.record {
            repeat(switches) { host.current = host.photos[it + 1].uri; waitForIdle() }
        }
        assertEquals(PhoneHostPass + setOf("EditorPreviewSlot") + Filmstrip + setOf("PhotoCell", "ContentSelectionBar"), counts.drawn, "$counts")
        // The strip centres the new photo, which brings one new cell in: that one, the one left and the one picked.
        assertEquals(switches * 3, counts["PhotoCell"], "$counts")
        assertEquals(switches, counts["FilmstripThumb"], "$counts")
        assertEquals(host.photos.take(switches + 1).map { it.uri.value to it.uri.value }, host.photosShown.distinct(), "the gestures are never for another photo")
    }

    @Test
    fun importedPhotoRecomposesItsOwnCell() = runPhone { host ->
        host.slots = EditorMediaSlotState.start(host.photos.map { it.uri.value }, emptyList(), null).markReady(host.photos[0].uri.value, host.photos[0])
        waitForIdle()
        val counts = CompositionCounter.record {
            // The first four cells are on screen.
            (1..3).forEach { host.slots = host.slots!!.markReady(host.photos[it].uri.value, host.photos[it]); waitForIdle() }
        }
        assertEquals(PhoneHostPass + Filmstrip + setOf("ProgressiveFilmstrip", "ProgressiveCell"), counts.drawn, "$counts")
        assertEquals(3, counts["ProgressiveCell"], "$counts")
        tagged("progressiveImportSlot:${host.photos[1].uri.value}").performClick()
        waitForIdle()
        assertEquals(4, host.pickedAt, "a cell that did not recompose calls the latest callback")
    }

    @Test
    fun phoneExportTickRecomposesTheRowsThatChange() = runPhone { host ->
        exportTicks(host, setOf("EditorExportSheet"))
    }

    @Test
    fun inspectorExportTickRecomposesTheRowsThatChange() = runInspector { host ->
        exportTicks(host, setOf("EditorExportPageBody", "EditorExportPageFooter"))
    }

    private fun ComposeUiTest.exportTicks(host: Host, content: Set<String>) {
        host.exportOpen = true
        host.exported = 0
        waitForIdle()
        val ticks = 10
        val counts = CompositionCounter.record {
            repeat(ticks) { host.exported = it + 1; waitForIdle() }
        }
        // Not the options, the button or a row that waits or is done. The first two of the last line pass on what those show.
        val counter = setOf("EditorExportResults", "EwmExportList", "EwmText", "EwmExportListDefaults.Progress", "EwmLinearProgress", "Probe")
        val row = setOf("ExportRow", "EwmExportListItem", "ExportThumbnail", "EwmIcon", "DoneMark", "EwmBusyGlyph")
        assertEquals(content + counter + row + setOf("ExportOptions", "ExportActions"), counts.drawn, "$counts")
        assertEquals(ticks * 2, counts["ExportRow"], "the photo that is done and the one that starts: $counts")
        click(EditorExportTags.Cancel)
        assertEquals(ticks, host.cancelledAt, "a button that did not recompose calls the latest callback")
    }

    /** The top bar is not recomposed by a tick; its buttons still call what the host passed last. */
    @Test
    fun backCallsTheLatestCallback() = runInspector { host ->
        sweep(host, EditorTestTags.panelControl(EditorTool.Adjust, "opacity"))
        click(EditorTestTags.Back)
        assertEquals(host.waterMark, host.backFrom)
    }

    private companion object {
        const val Ticks = 20
        const val Letters = 10
        fun typedText(letter: Int) = "typed" + "x".repeat(letter)

        val Phone = DpSize(390.dp, 844.dp)
        val Templates = List(3) { Template(it, "Template $it", null, null) }

        /** What a pass of the host itself runs: [EditorScreen] and the outer function of the shell. */
        val PhoneHostPass = setOf("EditorScreen", "EditorPhoneScreen", "EditorExportSheet")
        val InspectorHostPass = setOf("EditorScreen", "EditorInspectorScreen")
        val SliderRow = setOf("AdjustSliderControl", "SliderControl", "EwmSlider")
        val Filmstrip = setOf("EditorPhoneFilmstrip", "EditorPhoneFilmstripScaffold", "EwmFilmstripCell", "FilmstripThumb")
    }
}
