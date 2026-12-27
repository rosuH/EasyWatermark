package me.rosuh.easywatermark.ui.about

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import me.rosuh.cmonet.CMonet
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.platform.AndroidDynamicColorCapability
import me.rosuh.easywatermark.ui.MainViewModel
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The Android side of the two Android-only About switches (testmap `about-in-app-gallery`,
 * `about-wallpaper`): what MainActivity's callbacks call actually stores the choice.
 * The switches themselves are asserted in `L1ProductUiTest`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AboutPreferencesAppTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Before
    fun setUp() {
        stopKoin()
        val app = RuntimeEnvironment.getApplication()
        startKoin {
            androidContext(app)
            modules(module { single<Context> { app } })
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun waterMarkRepo(dir: File) = WaterMarkRepository(
        dataStore = PreferenceDataStoreFactory.create(produceFile = { File(dir, "wm.preferences_pb") }),
        defaultTextProvider = { "test" },
        tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
    )

    /** MainActivity's `onTogglePreferInAppGallery` → [MainViewModel.setPreferInAppGallery] → the user DataStore. */
    @Test
    fun preferInAppGallery_isStoredAndReachesTheViewModelsPreferences() = runBlocking {
        val dir = temporaryFolder.newFolder("ds")
        val userRepo = UserConfigRepository(
            PreferenceDataStoreFactory.create(produceFile = { File(dir, "user.preferences_pb") }),
        )
        // Read the store before the ViewModel exists: its collector would otherwise hold DataStore's init
        // lock while waiting for the main looper, which this runBlocking is blocking.
        assertFalse(userRepo.userPreferences.first().preferInAppGallery)
        val vm = MainViewModel(userRepo, waterMarkRepo(dir), TemplateRepository(templateDao = null, ioContext = Dispatchers.IO))

        vm.setPreferInAppGallery(true)
        awaitTrue("the switch on is stored") { userRepo.userPreferences.first().preferInAppGallery }
        assertTrue(userRepo.userPreferences.first().preferInAppGallery)
        awaitTrue("the switch on reaches the ViewModel") { vm.userPreferences.value.preferInAppGallery }
        assertTrue(vm.userPreferences.value.preferInAppGallery)

        vm.setPreferInAppGallery(false)
        awaitTrue("the switch off is stored") { !userRepo.userPreferences.first().preferInAppGallery }
        assertFalse(userRepo.userPreferences.first().preferInAppGallery)
    }

    /**
     * MainActivity's `onToggleFollowWallpaper` → [AboutViewModel.toggleFollowWallpaper] → cmonet's
     * stored preference: a fresh capability (the next launch) reads the same choice, and the
     * wallpaper accent is never available while the preference is off.
     */
    @Test
    fun followWallpaper_isStoredInCmonet_andGatesAvailability() {
        val app = RuntimeEnvironment.getApplication()
        CMonet.init(app, apply = false)
        val capability = AndroidDynamicColorCapability()
        val vm = AboutViewModel(waterMarkRepo(temporaryFolder.newFolder("wm")), capability)

        vm.toggleFollowWallpaper(true)
        assertTrue(capability.isFollowWallpaper())
        CMonet.init(app, apply = false)
        assertTrue("a new launch reads the stored choice", AndroidDynamicColorCapability().isFollowWallpaper())
        assertEquals(capability.isSystemSupported(), capability.isAvailable())

        vm.toggleFollowWallpaper(false)
        assertFalse(capability.isFollowWallpaper())
        assertFalse("off never applies the wallpaper accent", capability.isAvailable())
        CMonet.init(app, apply = false)
        assertFalse(AndroidDynamicColorCapability().isFollowWallpaper())
    }

    private suspend fun awaitTrue(what: String, condition: suspend () -> Boolean) {
        val reached = withTimeoutOrNull(10_000) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            while (!condition()) {
                kotlinx.coroutines.delay(25)
                Shadows.shadowOf(Looper.getMainLooper()).idle()
            }
            true
        }
        assertTrue("did not happen within 10 s: $what", reached == true)
    }
}
