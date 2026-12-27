package me.rosuh.easywatermark.ui

import android.app.Application
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.UserPreferences
import me.rosuh.easywatermark.data.model.WaterMark
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.ExportJobState
import me.rosuh.easywatermark.session.ExportOutcome
import me.rosuh.easywatermark.session.ExportPipelinePort
import me.rosuh.easywatermark.session.ExportTarget
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/** ADR-0050 on the Android host: which run a tap starts, and when a share run opens the share sheet. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class ShareRunHostTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private lateinit var vm: MainViewModel
    private val app: Application = RuntimeEnvironment.getApplication()
    private val batch = listOf(ImageInfo(MediaRef("content://a/1")), ImageInfo(MediaRef("content://a/2")))
    private val everyPhotoRendered = ExportJobState(
        isFinished = true, completedCount = 2, totalCount = 2, successCount = 2, processedCount = 2,
    )

    /** Its photos stay in progress, so the run is running for as long as the test needs. */
    private object EndlessPort : ExportPipelinePort {
        override suspend fun exportOne(imageInfo: ImageInfo, config: WaterMark, prefs: UserPreferences): ExportOutcome =
            awaitCancellation()
    }

    @Before
    fun setUp() {
        stopKoin()
        startKoin {
            androidContext(app)
            modules(module { single<Context> { app } })
        }
        fun store(name: String) = PreferenceDataStoreFactory.create(produceFile = { File(tmp.root, "$name.preferences_pb") })
        vm = MainViewModel(
            UserConfigRepository(store("user")),
            WaterMarkRepository(
                dataStore = store("wm"),
                defaultTextProvider = { "test" },
                tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
            ),
            TemplateRepository(templateDao = null, ioContext = Dispatchers.IO),
        )
        WatermarkSessionViewModel::class.java.getDeclaredField("exportPipeline").apply { isAccessible = true }.set(vm, EndlessPort)
    }

    @After
    fun tearDown() {
        vm.viewModelScope.cancel()
        stopKoin()
    }

    @Test
    fun aSecondTap_doesNotTurnTheRunningRunToTheOtherTarget() {
        vm.shareWithoutSaving(batch)
        assertTrue(vm.exportJobState.value.isSaving)
        vm.saveImage(app.contentResolver, batch)
        assertEquals(ExportTarget.ShareCache, vm.lastExportTarget.value)
        assertTrue("still a share run", vm.takeShareSheetOpen(everyPhotoRendered))
    }

    @Test
    fun shareSheet_opensOncePerShareRun() {
        vm.shareWithoutSaving(batch)
        assertFalse("running", vm.takeShareSheetOpen(vm.exportJobState.value))
        assertTrue(vm.takeShareSheetOpen(everyPhotoRendered))
        assertFalse("only once", vm.takeShareSheetOpen(everyPhotoRendered))
    }

    /** The photos in progress when the user cancels may still end well: every photo is then rendered. */
    @Test
    fun aCancelledShareRun_opensNoShareSheet_evenWithEveryPhotoRendered() {
        vm.shareWithoutSaving(batch)
        vm.cancelExport()
        assertFalse(vm.takeShareSheetOpen(everyPhotoRendered))
    }

    @Test
    fun aGalleryRun_opensNoShareSheet() {
        vm.saveImage(app.contentResolver, batch)
        assertEquals(ExportTarget.Gallery, vm.lastExportTarget.value)
        assertFalse(vm.takeShareSheetOpen(everyPhotoRendered))
    }
}
