package me.rosuh.easywatermark.session

import kotlinx.coroutines.runBlocking
import me.rosuh.easywatermark.data.datastore.createUserConfigDataStore
import me.rosuh.easywatermark.data.datastore.createWaterMarkDataStore
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.ui.LaunchScreenState
import me.rosuh.easywatermark.ui.LaunchScreenUiState
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Owner bug (iOS Release): in the editor, while the picked photo was still loading, About opened
 * and then closed by itself when the load landed. The publication every host uses for a landing
 * batch ([WatermarkSessionViewModel.publishEditorSelectionIf]: iOS progressive import, Android
 * picker commit, Desktop [DesktopSessionImport.publishBatch]) must leave About where the user put it.
 */
class AboutSurvivesBatchLandingTest {

    private fun <T> withSession(block: suspend (WatermarkSessionViewModel) -> T): T = runBlocking {
        val dir = File(System.getProperty("java.io.tmpdir"), "about-landing-${System.nanoTime()}")
        try {
            val session = WatermarkSessionViewModel(
                waterMarkRepo = WaterMarkRepository(
                    dataStore = createWaterMarkDataStore(dir),
                    defaultTextProvider = { "EasyWatermark" },
                    tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
                ),
                userConfigRepo = UserConfigRepository(createUserConfigDataStore(dir)),
            )
            block(session)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun progressiveImport_landingUnderAboutFromEditorShell_keepsAbout() = withSession { session ->
        // iOS: the editor shell is up before Session has the batch; About opened from it.
        session.dispatchAndAwait(AppIntent.OpenAbout(returnTo = LaunchScreenUiState.Editor))
        val first = ImageInfo(MediaRef("/tmp/ewm_src_1.jpg"))
        val second = ImageInfo(MediaRef("/tmp/ewm_src_2.jpg"))

        // Each Ready file publishes the batch so far.
        assertEquals(true, session.publishEditorSelectionIf({ true }, listOf(first), WaterMark.default))
        assertEquals(LaunchScreenUiState.About, session.launchScreenUiStateFlow.value.uiState)
        assertEquals(
            true,
            session.publishEditorSelectionIf({ true }, listOf(first, second), WaterMark.default),
        )
        val landed = session.launchScreenUiStateFlow.value
        assertEquals(LaunchScreenUiState.About, landed.uiState)
        assertEquals(LaunchScreenUiState.Editor, landed.aboutReturnUiState)
        assertEquals(listOf(first.uri, second.uri), landed.selectedImageList.map { it.uri })

        // The user leaves About: the editor with the whole batch.
        session.dispatchAndAwait(AppIntent.NavigateBack)
        val back = session.launchScreenUiStateFlow.value
        assertEquals(LaunchScreenUiState.Editor, back.uiState)
        assertEquals(2, back.selectedImageList.size)
    }

    @Test
    fun desktopAddMore_landingUnderAboutOverEditor_keepsAbout() = withSession { session ->
        val a = ImageInfo(MediaRef("/photos/a.jpg"))
        session.dispatchAndAwait(AppIntent.EnterEditor(selected = listOf(a)))
        session.dispatchAndAwait(AppIntent.OpenAbout(returnTo = LaunchScreenUiState.Editor))
        val b = ImageInfo(MediaRef("/photos/b.jpg"))
        DesktopSessionImport.publishBatch(session, listOf(a, b), WaterMark.default)
        val landed = session.launchScreenUiStateFlow.value
        assertEquals(LaunchScreenUiState.About, landed.uiState)
        assertEquals(2, landed.selectedImageList.size)
    }

    /** A drag committed while a stale batch publication was in flight survives under About too. */
    @Test
    fun mergeUnderAbout_prefersLiveOffsets() {
        val uri = MediaRef("file:///m.jpg")
        val stale = ImageInfo(uri = uri)
        val dragged = ImageInfo(uri = uri, offsetX = 0.2f, offsetY = 0.8f, hasCustomOffset = true)
        val before = LaunchScreenState(
            uiState = LaunchScreenUiState.About,
            aboutReturnUiState = LaunchScreenUiState.Editor,
            selectedImageList = listOf(stale),
            curImageInfo = stale,
        )
        val live = before.copy(selectedImageList = listOf(dragged), curImageInfo = dragged)
        val reduced = before.copy(waterMark = WaterMark.default.copy(text = "x"))
        val merged = mergeLaunchPreservingLiveImages(reduced, live, before)
        assertEquals(0.2f, merged.selectedImageList.single().offsetX)
        assertEquals(0.8f, merged.curImageInfo?.offsetY)
        assertEquals(LaunchScreenUiState.About, merged.uiState)
    }
}
