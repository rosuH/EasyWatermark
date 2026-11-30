@file:OptIn(ExperimentalTestApi::class)

package me.rosuh.easywatermark.uitest.haptics

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.rightClick
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.rosuh.easywatermark.data.model.ImageInfoUi
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkConfigChange
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.render.OverlayPreviewChrome
import me.rosuh.easywatermark.ui.GalleryImageGrid
import me.rosuh.easywatermark.ui.Image
import me.rosuh.easywatermark.ui.LiveOverlayPreview
import me.rosuh.easywatermark.ui.LocalPreviewInteraction
import me.rosuh.easywatermark.ui.PreviewInteraction
import me.rosuh.easywatermark.ui.editor.EditorPhoneFilmstripCounter
import me.rosuh.easywatermark.ui.editor.EditorPhoneFilmstripScaffold
import me.rosuh.easywatermark.ui.emptyOverlayCellFor
import me.rosuh.easywatermark.ui.haptics.ComposeEwmHaptics
import me.rosuh.easywatermark.ui.haptics.EwmHapticEvent
import me.rosuh.easywatermark.ui.haptics.EwmHaptics
import me.rosuh.easywatermark.ui.haptics.LocalEwmHaptics
import me.rosuh.easywatermark.ui.haptics.composeType
import me.rosuh.easywatermark.ui.haptics.currentEwmHaptics
import me.rosuh.easywatermark.ui.icons.EwmIcons
import me.rosuh.easywatermark.ui.kit.content.EwmStickerTile
import me.rosuh.easywatermark.ui.kit.foundation.ewmContextMenuTrigger
import me.rosuh.easywatermark.ui.kit.inputs.EwmIconButton
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegment
import me.rosuh.easywatermark.ui.kit.inputs.EwmSegmentedControl
import me.rosuh.easywatermark.ui.kit.inputs.EwmSlider
import me.rosuh.easywatermark.ui.kit.inputs.EwmSwitch
import me.rosuh.easywatermark.ui.overlayCellFrom
import me.rosuh.easywatermark.ui.theme.AppTheme
import me.rosuh.easywatermark.ui.theme.EwmTheme
import me.rosuh.easywatermark.ui.theme.MotionPolicy
import me.rosuh.easywatermark.ui.withOffset
import me.rosuh.easywatermark.uitest.kit.KitTestHost
import me.rosuh.easywatermark.uitest.kit.KitTheme

/** Records what the window's haptics were asked to play. */
private class RecordingHaptics : EwmHaptics {
    val events = mutableListOf<EwmHapticEvent>()
    override fun perform(event: EwmHapticEvent) {
        events += event
    }
    fun count(event: EwmHapticEvent) = events.count { it == event }
}

/** Records Compose's own haptics: anything here bypassed [EwmHaptics]. */
private class RecordingComposeHaptics : HapticFeedback {
    val types = mutableListOf<HapticFeedbackType>()
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        types += hapticFeedbackType
    }
}

/**
 * Each event of guide 05's haptic table fires once at its moment, through the window's [EwmHaptics]
 * (never Compose's own feedback); keys, programmatic changes and further frames of a drag stay
 * silent; the motion level does not mute them; and the controls the table leaves out never vibrate.
 */
class EwmHapticsUiTest {
    private val haptics = RecordingHaptics()
    private val compose = RecordingComposeHaptics()

    @Composable
    private fun Recorded(
        theme: KitTheme = KitTheme.DarkTouch,
        motion: MotionPolicy = MotionPolicy.Full,
        size: DpSize = DpSize(480.dp, 480.dp),
        content: @Composable () -> Unit,
    ) {
        KitTestHost(theme, size, motion) {
            CompositionLocalProvider(LocalEwmHaptics provides haptics, LocalHapticFeedback provides compose) { content() }
        }
    }

    private fun assertNoComposeHaptics() = assertEquals(emptyList(), compose.types, "Compose's own haptics bypass EwmHaptics")

    // region Stage (PreviewGestures): snap and remove zone

    private fun bitmap(width: Int, height: Int, color: Color): ImageBitmap {
        val bitmap = ImageBitmap(width, height)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(width.toFloat(), height.toFloat())) { drawRect(color) }
        return bitmap
    }

    @Composable
    private fun RecordedStage(content: @Composable () -> Unit) {
        AppTheme {
            CompositionLocalProvider(LocalEwmHaptics provides haptics, LocalHapticFeedback provides compose) { content() }
        }
    }

    @Test
    fun centreSnap_firesOncePerEntry_notOnEveryFrameInside() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 60, Color.Red)
        val config = WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, degree = 0f)
        var overlay by mutableStateOf(overlayCellFrom(cell, config, .1f, .1f, 300))
        var commits = 0
        setContent {
            RecordedStage {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", config, {}, {})) {
                    LiveOverlayPreview(
                        OverlayPreviewChrome.LiveLayers, photo, overlay, null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { x, y -> commits++; overlay = overlay.withOffset(x, y) },
                        renderGestureCell = { cell },
                    )
                }
            }
        }
        val surface = onNodeWithTag("previewGestureSurface")
        surface.performTouchInput {
            down(Offset(width * .2f, height * .2f))
            moveTo(Offset(width * .5f + 2f, height * .5f - 2f))
        }
        runOnIdle { assertEquals(listOf(EwmHapticEvent.Snap), haptics.events) }
        // Frames that stay on the lines do not tick again.
        surface.performTouchInput {
            moveTo(Offset(width * .5f - 2f, height * .5f + 1f))
            moveTo(Offset(width * .5f + 1f, height * .5f))
        }
        runOnIdle { assertEquals(1, haptics.count(EwmHapticEvent.Snap)) }
        // Leaving past the exit threshold and coming back is a new entry.
        surface.performTouchInput {
            moveTo(Offset(width * .8f, height * .8f))
            moveTo(Offset(width * .5f, height * .5f))
            up()
        }
        waitUntil { commits == 1 }
        runOnIdle {
            assertEquals(2, haptics.count(EwmHapticEvent.Snap))
            assertEquals(listOf(EwmHapticEvent.Snap, EwmHapticEvent.Snap), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun angleSnap_firesOnceOnTheRotateHandle() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 60, Color.Red)
        var mark by mutableStateOf(WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, textSize = 14f, degree = 25f))
        val transforms = mutableListOf<WatermarkConfigChange.Transform>()
        setContent {
            RecordedStage {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction("photo", mark, { change ->
                    val t = change as WatermarkConfigChange.Transform
                    transforms += t
                    mark = mark.copy(textSize = t.size, degree = t.degree)
                }, {})) {
                    LiveOverlayPreview(
                        OverlayPreviewChrome.LiveLayers, photo, overlayCellFrom(cell, mark, .4f, .4f, 300), null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { _, _ -> },
                        renderGestureCell = { cell },
                    )
                }
            }
        }
        onNodeWithTag("previewGestureSurface").performTouchInput { click(Offset(width * .5f, height * .5f)) }
        runOnIdle { assertEquals(emptyList(), haptics.events, "selecting is not a haptic event") }
        onNodeWithTag("previewSelectionRotate").performTouchInput {
            down(center)
            moveBy(Offset(19.6f, -12.5f))
            moveBy(Offset(0.5f, -0.3f))
            up()
        }
        waitUntil { transforms.size == 1 }
        runOnIdle {
            assertEquals(0f, transforms.single().degree, 0.01f)
            assertEquals(listOf(EwmHapticEvent.Snap), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun removeZone_firesOnEntryOnly_andAgainAfterLeaving() = runComposeUiTest {
        val photo = bitmap(300, 300, Color.White)
        val cell = bitmap(60, 30, Color.Red)
        val config = WaterMark.default.copy(tileMode = WatermarkTileMode.CLAMP, degree = 0f)
        var overlay by mutableStateOf(overlayCellFrom(cell, config, .4f, .4f, 300))
        var cleared = 0
        setContent {
            RecordedStage {
                CompositionLocalProvider(LocalPreviewInteraction provides PreviewInteraction(
                    "photo", config, {}, {},
                    onClear = { cleared++; overlay = emptyOverlayCellFor(config, 300) },
                )) {
                    LiveOverlayPreview(
                        OverlayPreviewChrome.LiveLayers, photo, overlay, null,
                        modifier = Modifier.size(width = 300.dp, height = 348.dp),
                        onOffsetCommit = { x, y -> overlay = overlay.withOffset(x, y) },
                        renderGestureCell = { cell },
                    )
                }
            }
        }
        val surface = onNodeWithTag("previewGestureSurface")
        surface.performTouchInput {
            down(Offset(width * .5f, height * .45f))
            moveTo(Offset(width * .5f, height * .55f))
        }
        val surfaceBounds = surface.fetchSemanticsNode().boundsInRoot
        val trash = onNodeWithTag("previewDragTrashZone").fetchSemanticsNode().boundsInRoot.center - surfaceBounds.topLeft
        runOnIdle { assertEquals(0, haptics.count(EwmHapticEvent.RemoveZoneEnter)) }
        surface.performTouchInput { moveTo(trash) }
        runOnIdle { assertEquals(1, haptics.count(EwmHapticEvent.RemoveZoneEnter)) }
        surface.performTouchInput {
            moveTo(trash + Offset(2f, 1f))
            moveTo(trash + Offset(-1f, 0f))
        }
        runOnIdle { assertEquals(1, haptics.count(EwmHapticEvent.RemoveZoneEnter), "still inside: no repeat") }
        surface.performTouchInput { moveTo(Offset(width * .75f, height * .45f)) }
        runOnIdle { assertEquals(1, haptics.count(EwmHapticEvent.RemoveZoneEnter), "leaving is silent") }
        surface.performTouchInput { moveTo(trash) }
        runOnIdle { assertEquals(2, haptics.count(EwmHapticEvent.RemoveZoneEnter)) }
        surface.performTouchInput { up() }
        waitUntil { cleared == 1 }
        runOnIdle {
            assertEquals(2, haptics.count(EwmHapticEvent.RemoveZoneEnter), "the drop itself is silent")
            assertTrue(haptics.events.all { it == EwmHapticEvent.RemoveZoneEnter || it == EwmHapticEvent.Snap })
        }
        assertNoComposeHaptics()
    }

    // endregion
    // region Filmstrip: photo change

    @Test
    fun filmstrip_tapTicksOnce_keysAndProgrammaticChangesAreSilent() = runComposeUiTest {
        val items = listOf("a", "b", "c", "d", "e")
        var selected by mutableStateOf<String?>("a")
        var userPicks = 0
        setContent {
            Recorded(size = DpSize(390.dp, 200.dp)) {
                EditorPhoneFilmstripScaffold(
                    items = items,
                    keyOf = { it },
                    selectedKey = selected,
                    canSelect = { true },
                    onItemSelected = { selected = it; userPicks++ },
                    testTag = "strip",
                ) { item, _, _, onClick ->
                    Box(Modifier.size(EwmTheme.size.thumbTouch).testTag("cell-$item").clickable(onClick = onClick))
                }
            }
        }
        onNodeWithTag("cell-b").performClick()
        runOnIdle {
            assertEquals("b", selected)
            assertEquals(listOf(EwmHapticEvent.PhotoChange), haptics.events)
        }
        // The photo in use again: nothing changes, nothing ticks.
        onNodeWithTag("cell-b").performClick()
        runOnIdle { assertEquals(1, haptics.events.size) }
        // The host moves the selection (delete, import, session restore): silent.
        runOnIdle { selected = "d" }
        waitForIdle()
        runOnIdle { assertEquals(1, haptics.events.size) }
        // Arrow keys are not a finger (guide 05 "只回应手指").
        onNodeWithTag("strip").requestFocus()
        onNodeWithTag("strip").performKeyInput { pressKey(Key.DirectionRight) }
        runOnIdle {
            assertEquals("e", selected)
            assertEquals(1, haptics.events.size)
            assertEquals(2, userPicks)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun filmstrip_swipeSettlingOnANewPhotoTicksOnce() = runComposeUiTest {
        val items = (1..9).map { "p$it" }
        var selected by mutableStateOf<String?>("p1")
        var picks = 0
        setContent {
            Recorded(size = DpSize(390.dp, 200.dp)) {
                EditorPhoneFilmstripScaffold(
                    items = items,
                    keyOf = { it },
                    selectedKey = selected,
                    canSelect = { true },
                    onItemSelected = { selected = it; picks++ },
                    testTag = "strip",
                ) { item, _, _, onClick ->
                    Box(Modifier.size(EwmTheme.size.thumbTouch).testTag("cell-$item").clickable(onClick = onClick))
                }
            }
        }
        onNodeWithTag("strip").performTouchInput { swipeLeft(startX = centerX + width / 4, endX = centerX - width / 4) }
        waitForIdle()
        runOnIdle {
            assertEquals(1, picks, "the settle picks one photo")
            assertEquals(listOf(EwmHapticEvent.PhotoChange), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun filmstripCounter_previousNextTickOnce_andNotAtTheEnds() = runComposeUiTest {
        val photos = (1..3).map { ImageInfoUi(MediaRef("photo-$it")) }
        var selected by mutableStateOf(photos[0])
        setContent {
            Recorded(size = DpSize(390.dp, 120.dp)) {
                EditorPhoneFilmstripCounter(photos, selected, progressive = null, onImageSelected = { selected = it }, showCount = true)
            }
        }
        onAllNodesWithContentDescription("Next").onFirst().performClick()
        runOnIdle {
            assertEquals(photos[1], selected)
            assertEquals(listOf(EwmHapticEvent.PhotoChange), haptics.events)
        }
        onAllNodesWithContentDescription("Previous").onFirst().performClick()
        runOnIdle { assertEquals(2, haptics.count(EwmHapticEvent.PhotoChange)) }
        // At the first photo ‹ goes nowhere: no change, no tick.
        onAllNodesWithContentDescription("Previous").onFirst().performClick()
        runOnIdle {
            assertEquals(photos[0], selected)
            assertEquals(2, haptics.events.size)
        }
        assertNoComposeHaptics()
    }

    // endregion
    // region Long press: menu, tooltip, sticker manage

    @Test
    fun contextTrigger_touchLongPressTicks_rightClickDoesNot_inEveryMotionLevel() {
        for (motion in MotionPolicy.entries) {
            haptics.events.clear()
            runComposeUiTest {
                var opened = 0
                setContent {
                    Recorded(motion = motion) {
                        Box(Modifier.size(120.dp).testTag("row").ewmContextMenuTrigger { opened++ })
                    }
                }
                touchLongPress(onNodeWithTag("row"))
                runOnIdle {
                    assertEquals(1, opened)
                    assertEquals(listOf(EwmHapticEvent.LongPress), haptics.events, "motion $motion must not mute haptics")
                }
                onNodeWithTag("row").performMouseInput { rightClick() }
                runOnIdle {
                    assertEquals(2, opened)
                    assertEquals(1, haptics.events.size, "a right click is not a long press")
                }
                onNodeWithTag("row").performTouchInput { click() }
                runOnIdle { assertEquals(1, haptics.events.size) }
            }
        }
        assertNoComposeHaptics()
    }

    @Test
    fun iconButtonTooltip_touchLongPressTicksOnce_tapDoesNot() = runComposeUiTest {
        var clicks = 0
        setContent {
            Recorded {
                EwmIconButton(EwmIcons.About, "About", onClick = { clicks++ }, modifier = Modifier.testTag("button"))
            }
        }
        onNodeWithTag("button").performTouchInput { click() }
        runOnIdle {
            assertEquals(1, clicks)
            assertEquals(emptyList(), haptics.events, "a button press does not vibrate")
        }
        touchLongPress(onNodeWithTag("button"))
        runOnIdle {
            assertEquals(1, clicks, "the long press shows the name, not the click")
            assertEquals(listOf(EwmHapticEvent.LongPress), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun stickerTile_longPressTicksOnce_throughEwmHapticsOnly() = runComposeUiTest {
        var manage = 0
        var applied = 0
        setContent {
            Recorded {
                EwmStickerTile(
                    art = null,
                    name = "Mine",
                    applied = false,
                    onClick = { applied++ },
                    modifier = Modifier.size(80.dp).testTag("tile"),
                    onLongClick = { manage++ },
                )
            }
        }
        onNodeWithTag("tile").performTouchInput { click() }
        runOnIdle {
            assertEquals(1, applied)
            assertEquals(emptyList(), haptics.events, "applying is not a haptic event")
        }
        touchLongPress(onNodeWithTag("tile"))
        runOnIdle {
            assertEquals(1, manage)
            assertEquals(listOf(EwmHapticEvent.LongPress), haptics.events)
        }
        // combinedClickable's built-in long-press feedback is off: no second buzz.
        assertNoComposeHaptics()
    }

    // endregion
    // region In-app gallery: tap select, drag-select

    private fun galleryImages() = (1..12).map { Image(it, MediaRef("g$it"), "g$it.jpg", 1L, 0L) }

    @Composable
    private fun Gallery(images: List<Image>, selected: SnapshotStateList<Int>) {
        Recorded(size = DpSize(400.dp, 400.dp)) {
            GalleryImageGrid(
                images = images,
                isSelected = { it.id in selected },
                onSetSelected = { image, _, on ->
                    if (on) { if (image.id !in selected) selected += image.id } else selected -= image.id
                },
                minCellSize = 96.dp,
            ) { image, _, modifier -> Box(modifier.testTag("thumb-${image.id}")) }
        }
    }

    @Test
    fun gallery_tapSelectTicksOncePerTap() = runComposeUiTest {
        val selected = mutableStateListOf<Int>()
        setContent { Gallery(galleryImages(), selected) }
        onAllNodesWithTag("galleryImageCard")[0].performClick()
        runOnIdle {
            assertEquals(listOf(1), selected.toList())
            assertEquals(listOf(EwmHapticEvent.TapSelect), haptics.events)
        }
        onAllNodesWithTag("galleryImageCard")[0].performClick()
        runOnIdle {
            assertEquals(emptyList(), selected.toList())
            assertEquals(listOf(EwmHapticEvent.TapSelect, EwmHapticEvent.TapSelect), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun gallery_dragSelectStartsWithOneLongPress_thenStepsAtMostOncePerCell() = runComposeUiTest {
        val selected = mutableStateListOf<Int>()
        setContent { Gallery(galleryImages(), selected) }
        val cards = onAllNodesWithTag("galleryImageCard")
        val first = cards[0].fetchSemanticsNode().boundsInRoot
        val fourth = cards[3].fetchSemanticsNode().boundsInRoot
        // The drag keeps a frame loop for edge auto-scroll: drive the clock by hand.
        mainClock.autoAdvance = false
        cards[0].performTouchInput { down(center) }
        mainClock.advanceTimeBy(1_000)
        cards[0].performTouchInput {
            // Across the row: three more cells under the finger, in small steps.
            val step = (fourth.center.x - first.center.x) / 12f
            repeat(12) {
                moveBy(Offset(step, 0f))
            }
            up()
        }
        mainClock.advanceTimeBy(500)
        runOnIdle {
            assertTrue(selected.size >= 2, "drag-select painted a range: $selected")
            assertEquals(1, haptics.count(EwmHapticEvent.LongPress), "the drag starts with one long press")
            val steps = haptics.count(EwmHapticEvent.DragSelectStep)
            assertTrue(steps in 1..(selected.size - 1), "one step at most per newly covered cell, got $steps for $selected")
            assertEquals(0, haptics.count(EwmHapticEvent.TapSelect), "the release is not a tap")
        }
        assertNoComposeHaptics()
    }

    // endregion
    // region What never vibrates, and the fallback

    @Test
    fun controlsOutsideTheTable_neverVibrate() = runComposeUiTest {
        var segment by mutableStateOf("a")
        var on by mutableStateOf(false)
        var value by mutableStateOf(50f)
        setContent {
            Recorded {
                Column {
                    EwmSegmentedControl(
                        items = listOf(EwmSegment("a", "Text"), EwmSegment("b", "Sticker")),
                        selected = segment,
                        onSelect = { segment = it },
                        contentDescription = "Mode",
                        itemTestTag = { "seg-$it" },
                    )
                    EwmSwitch(on, { on = it }, Modifier.testTag("switch"))
                    EwmSlider("Size", value, { value = it }, Modifier.testTag("slider"), step = 10f)
                }
            }
        }
        onNodeWithTag("seg-b").performClick()
        onNodeWithTag("switch").performClick()
        onNodeWithTag("slider").performTouchInput { swipeLeft(startX = right - 2f, endX = left + 2f) }
        runOnIdle {
            assertEquals("b", segment)
            assertTrue(on)
            assertEquals(emptyList(), haptics.events)
        }
        assertNoComposeHaptics()
    }

    @Test
    fun withoutAHost_composeTypesFromGuide05Play() = runComposeUiTest {
        var fallback: EwmHaptics? = null
        setContent {
            KitTestHost(KitTheme.DarkTouch) {
                CompositionLocalProvider(LocalHapticFeedback provides compose) { fallback = currentEwmHaptics() }
            }
        }
        runOnIdle {
            assertTrue(fallback is ComposeEwmHaptics)
            EwmHapticEvent.entries.forEach { fallback!!.perform(it) }
            assertEquals(
                listOf(
                    HapticFeedbackType.SegmentTick,
                    HapticFeedbackType.TextHandleMove,
                    HapticFeedbackType.LongPress,
                    HapticFeedbackType.LongPress,
                    HapticFeedbackType.SegmentFrequentTick,
                    HapticFeedbackType.SegmentTick,
                ),
                compose.types,
            )
            assertEquals(compose.types, EwmHapticEvent.entries.map { it.composeType })
        }
    }

    // endregion
}

/** A touch press held past `delay-long-press` and the platform long-press timeout, then lifted. */
private fun ComposeUiTest.touchLongPress(node: SemanticsNodeInteraction) {
    node.performTouchInput { down(center) }
    mainClock.advanceTimeBy(800)
    node.performTouchInput { up() }
    waitForIdle()
}
