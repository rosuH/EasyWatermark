@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import me.rosuh.easywatermark.font.FontEntry
import me.rosuh.easywatermark.font.FontSourceTab
import me.rosuh.easywatermark.font.FontStyleCapability
import me.rosuh.easywatermark.ui.EditorLayoutClass
import me.rosuh.easywatermark.ui.editorLayoutClass
import me.rosuh.easywatermark.ui.EditorScreen
import me.rosuh.easywatermark.ui.EditorUiIcons
import me.rosuh.easywatermark.ui.FontPanelEvent
import me.rosuh.easywatermark.ui.FontPanelUiState
import me.rosuh.easywatermark.ui.SharedProductDrawables
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/**
 * The real phone shell for the Font and Color panel tests (UI refresh 4B). The host stands in for
 * the session and the `FontPanelSession`: colour, paint style and weight land in the watermark; a
 * font pick lands as the repository writes it (font and its fallback weight in one edit), the source
 * tab and the list follow the font events.
 */
internal class FontColorShell(initial: WaterMark = WaterMark.default) {
    var waterMark by mutableStateOf(initial)
    var fonts by mutableStateOf(
        FontPanelUiState(
            systemFonts = listOf(
                FontEntry(Georgia, "Georgia"),
                FontEntry(Symbols, "Symbols"),
                FontEntry(WatermarkFontRef.System("test", "Times New Roman"), "Times New Roman"),
            ),
        ),
    )
    val changes = mutableListOf<WatermarkConfigChange>()
    val fontEvents = mutableListOf<FontPanelEvent>()
    var backEnabled = false
    var onBack: () -> Unit = {}

    /** The weights each font has; the rest have all four. */
    var styles: (WatermarkFontRef) -> Set<TextTypeface> = { if (it == Symbols) setOf(TextTypeface.Normal) else FontStyleCapability.All.styles }

    fun apply(change: WatermarkConfigChange) {
        changes += change
        waterMark = when (change) {
            is WatermarkConfigChange.Color -> waterMark.copy(textColor = change.color)
            is WatermarkConfigChange.TextStyle -> waterMark.copy(textStyle = change.style)
            is WatermarkConfigChange.Typeface -> waterMark.copy(textTypeface = change.typeface)
            is WatermarkConfigChange.MarkMode -> waterMark.copy(markMode = change.mode)
            else -> waterMark
        }
    }

    fun onFontEvent(event: FontPanelEvent) {
        fontEvents += event
        when (event) {
            is FontPanelEvent.SourceTab -> fonts = fonts.copy(sourceTab = event.tab)
            is FontPanelEvent.SearchQuery -> fonts = fonts.copy(searchQuery = event.query)
            FontPanelEvent.ClearSearch -> fonts = fonts.copy(searchQuery = "")
            is FontPanelEvent.Select -> {
                val capability = FontStyleCapability(styles(event.ref))
                fonts = fonts.copy(
                    selectedRef = event.ref,
                    supportedStyles = capability,
                    currentDisplayName = (fonts.systemFonts + fonts.importedFonts).firstOrNull { it.ref == event.ref }?.displayName.orEmpty(),
                )
                waterMark = waterMark.copy(fontRef = event.ref, textTypeface = capability.normalize(waterMark.textTypeface))
            }
            else -> Unit
        }
    }

    /** The last font event the user caused (the list's sampling requests left out). */
    fun lastFontIntent(): FontPanelEvent = fontEvents.last { it !is FontPanelEvent.VisibleEntries }

    fun showImported(entries: List<FontEntry>) {
        fonts = fonts.copy(importedFonts = entries, sourceTab = FontSourceTab.Imported)
    }

    companion object {
        val Georgia = WatermarkFontRef.System("test", "Georgia")
        val Symbols = WatermarkFontRef.System("test", "Symbols")
    }
}

internal val FontColorPhone = DpSize(390.dp, 844.dp)
private val photo = ImageInfoUi(MediaRef("/tmp/font-color-photo.jpg"), width = 4000, height = 3000)

internal fun runFontColorShell(
    theme: KitTheme = KitTheme.DarkTouch,
    size: DpSize = FontColorPhone,
    shell: FontColorShell = FontColorShell(),
    layoutDirection: LayoutDirection = LayoutDirection.Ltr,
    block: ComposeUiTest.(FontColorShell) -> Unit,
) = runComposeUiTest {
    setContent { KitTestHost(theme, size, MotionPolicy.Off, layoutDirection) { FontColorShellContent(shell, editorLayoutClass(size.width.value, size.height.value)) } }
    waitForIdle()
    block(shell)
}

@Composable
internal fun FontColorShellContent(shell: FontColorShell, layoutClass: EditorLayoutClass = EditorLayoutClass.Compact) {
    EditorScreen(
        imageList = listOf(photo),
        waterMark = shell.waterMark,
        selectedImage = photo,
        templates = emptyList(),
        icons = EditorUiIcons(
            back = SharedProductDrawables.backPainter(),
            addMoreImages = SharedProductDrawables.pickerImagePainter(),
            save = SharedProductDrawables.savePainter(),
            about = SharedProductDrawables.aboutPainter(),
            templateList = SharedProductDrawables.templateListPainter(),
        ),
        preview = { modifier -> Box(modifier.testTag("testPreview")) },
        thumbnail = { _, _, modifier -> Box(modifier) },
        optionItem = { _, _ -> },
        colorOption = { _, _, _ -> },
        iconOption = { _, _, _ -> },
        onBack = {},
        onAddMoreImages = {},
        onShowSaveDialog = {},
        onGoAboutScreen = {},
        onImageSelected = {},
        onConfigChange = shell::apply,
        onUseTemplate = {},
        onAddTemplate = {},
        onUpdateTemplate = {},
        onDeleteTemplate = {},
        layoutClass = layoutClass,
        fontPanelState = shell.fonts,
        onFontPanelEvent = shell::onFontEvent,
        overlayBackHandler = { enabled, onBack ->
            shell.backEnabled = enabled
            shell.onBack = onBack
        },
        legacyEditor = false,
    )
}
