package me.rosuh.easywatermark.platform

import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import androidx.core.content.FileProvider
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.suspendCoroutineUninterceptedOrReturn
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withTimeout
import me.rosuh.easywatermark.BuildConfig
import me.rosuh.easywatermark.data.model.MediaRef
import me.rosuh.easywatermark.data.model.ImageInfo
import me.rosuh.easywatermark.data.model.WatermarkTileMode
import me.rosuh.easywatermark.data.repo.TemplateRepository
import me.rosuh.easywatermark.data.repo.UserConfigRepository
import me.rosuh.easywatermark.data.repo.WaterMarkRepository
import me.rosuh.easywatermark.session.MediaLibraryPort
import me.rosuh.easywatermark.session.WatermarkSessionViewModel
import me.rosuh.easywatermark.ui.Action
import me.rosuh.easywatermark.ui.Image
import me.rosuh.easywatermark.ui.LaunchScreenState
import me.rosuh.easywatermark.ui.LaunchScreenUiState
import me.rosuh.easywatermark.ui.MainViewModel
import me.rosuh.easywatermark.utils.bitmap.loadDescriptorNatives
import me.rosuh.easywatermark.utils.ktx.toMediaRef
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * L1 behavior: production share-in enters Editor with original content URIs (no share_sources copy).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = Application::class)
class AndroidShareInDirectUriBehaviorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Before
    fun setUp() {
        val cacheField = FileProvider::class.java.getDeclaredField("sCache")
        cacheField.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (cacheField.get(null) as MutableMap<*, *>).clear()
        stopKoin()
        val app = RuntimeEnvironment.getApplication()
        loadDescriptorNatives(app.cacheDir)
        startKoin {
            androidContext(app)
            modules(
                module {
                    single<Context> { app }
                },
            )
        }
    }

    @After
    fun tearDown() {
        stopKoin()
    }

    private fun writePng(file: File, color: Int = 0xFF112233.toInt()): Uri {
        file.parentFile?.mkdirs()
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(file).use { out ->
            assertTrue(bmp.compress(Bitmap.CompressFormat.PNG, 100, out))
        }
        bmp.recycle()
        val context = RuntimeEnvironment.getApplication()
        return FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            file,
        )
    }

    private fun newViewModel(name: String = "ds"): MainViewModel {
        val dir = temporaryFolder.newFolder(name)
        val wmStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "wm.preferences_pb") },
        )
        val userStore = PreferenceDataStoreFactory.create(
            produceFile = { File(dir, "user.preferences_pb") },
        )
        val waterMarkRepo = WaterMarkRepository(
            dataStore = wmStore,
            defaultTextProvider = { "test" },
            tileModeFromStorageId = { WatermarkTileMode.fromStorageId(it) },
        )
        val userRepo = UserConfigRepository(userStore)
        val templateRepo = TemplateRepository(templateDao = null, ioContext = Dispatchers.IO)
        return MainViewModel(userRepo, waterMarkRepo, templateRepo)
    }

    private suspend fun awaitSelection(vm: MainViewModel, expected: List<Uri>) {
        repeat(40) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (vm.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value } ==
                expected.map { it.toString() }
            ) return
            kotlinx.coroutines.delay(25)
        }
        assertEquals(
            expected.map { it.toString() },
            vm.launchScreenUiStateFlow.value.selectedImageList.map { it.uri.value },
        )
    }

    @Test
    fun systemPicker_replacesOnFresh_appendsDeduplicatedAndPreservesFocus_emptyIsNoOp() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.cacheDir, "compressor/picker-selection").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val b = writePng(File(dir, "b.png"))
        val c = writePng(File(dir, "c.png"))
        val vm = newViewModel()
        vm.userPreferences.first()

        vm.process(Action.SystemPickerImageSelected(listOf(a)))
        awaitSelection(vm, listOf(a))
        assertEquals(a.toString(), vm.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)

        vm.process(Action.SystemPickerImageSelected(listOf(b)))
        awaitSelection(vm, listOf(b))
        assertEquals(
            "fresh picker selection replaces the old focus",
            b.toString(),
            vm.launchScreenUiStateFlow.value.curImageInfo?.uri?.value,
        )

        vm.process(Action.SystemPickerImageSelected(listOf(b, c), append = true))
        awaitSelection(vm, listOf(b, c))
        assertEquals(
            "append keeps the existing focus",
            b.toString(),
            vm.launchScreenUiStateFlow.value.curImageInfo?.uri?.value,
        )

        val before = vm.launchScreenUiStateFlow.value
        vm.process(Action.SystemPickerImageSelected(emptyList(), append = true))
        kotlinx.coroutines.delay(50)
        val after = vm.launchScreenUiStateFlow.value
        assertEquals(before.selectedImageList.map { it.uri }, after.selectedImageList.map { it.uri })
        assertEquals(before.curImageInfo?.uri, after.curImageInfo?.uri)
    }

    @Test
    fun selectGallery_appendRetainsFocusAndDeduplicatesUris() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.cacheDir, "compressor/gallery-selection").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val b = writePng(File(dir, "b.png"))
        val vm = newViewModel()
        vm.userPreferences.first()
        vm.process(Action.SystemPickerImageSelected(listOf(a)))
        awaitSelection(vm, listOf(a))

        fun galleryImage(uri: Uri) = Image(0, uri.toMediaRef(), uri.lastPathSegment.orEmpty(), 1L, 0L)
        vm.selectGallery(listOf(galleryImage(a), galleryImage(b)), append = true)
        awaitSelection(vm, listOf(a, b))
        assertEquals(a.toString(), vm.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
    }

    @Test
    fun selectGallery_freshReplacesThenAppendPreservesSelection() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.cacheDir, "compressor/gallery-fresh").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val b = writePng(File(dir, "b.png"))
        val c = writePng(File(dir, "c.png"))
        val vm = newViewModel()
        vm.process(Action.SystemPickerImageSelected(listOf(a)))
        awaitSelection(vm, listOf(a))

        fun galleryImage(uri: Uri) = Image(0, uri.toMediaRef(), uri.lastPathSegment.orEmpty(), 1L, 0L)
        vm.selectGallery(listOf(galleryImage(b), galleryImage(b)))
        awaitSelection(vm, listOf(b))
        assertEquals(b.toMediaRef(), vm.launchScreenUiStateFlow.value.curImageInfo?.uri)
        vm.selectGallery(listOf(galleryImage(c), galleryImage(b)), append = true)
        awaitSelection(vm, listOf(b, c))
        assertEquals(b.toMediaRef(), vm.launchScreenUiStateFlow.value.curImageInfo?.uri)
    }

    @Test
    fun pickerAppend_waitingForPublicationRetainsLatestOffset() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.cacheDir, "compressor/picker-publish-race").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val b = writePng(File(dir, "b.png"))
        val vm = newViewModel()
        vm.process(Action.SystemPickerImageSelected(listOf(a)))
        awaitSelection(vm, listOf(a))
        val before = vm.launchScreenUiStateFlow.value
        val mutexField = WatermarkSessionViewModel::class.java.getDeclaredField("sessionMutex")
        mutexField.isAccessible = true
        val mutex = mutexField.get(vm) as Mutex
        val commitMethod = MainViewModel::class.java.getDeclaredMethod(
            "commitPickedImages", List::class.java, List::class.java,
            Boolean::class.javaPrimitiveType, LaunchScreenState::class.java, Continuation::class.java,
        ).apply { isAccessible = true }

        withTimeout(2_000) {
            while (!mutex.tryLock()) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(25)
            }
        }
        val commit = async(start = CoroutineStart.UNDISPATCHED) {
            suspendCoroutineUninterceptedOrReturn<Any?> { continuation ->
                commitMethod.invoke(vm, listOf(ImageInfo(b.toMediaRef())), emptyList<Image>(), true, before, continuation)
            }
        }
        try {
            assertFalse("append must wait behind the existing publication", commit.isCompleted)
            vm.applyOffset(before.selectedImageList.single().copy(offsetX = 0.2f, offsetY = 0.7f))
        } finally {
            mutex.unlock()
        }
        try {
            awaitSelection(vm, listOf(a, b))
            withTimeout(2_000) {
                while (!commit.isCompleted) {
                    Shadows.shadowOf(Looper.getMainLooper()).idle()
                    kotlinx.coroutines.delay(25)
                }
            }
            commit.await()
            val after = vm.launchScreenUiStateFlow.value
            assertEquals(0.2f, after.selectedImageList.first().offsetX)
            assertEquals(0.7f, after.curImageInfo!!.offsetY)
            assertTrue(after.curImageInfo === after.selectedImageList.first())
        } finally {
            commit.cancel()
            Shadows.shadowOf(Looper.getMainLooper()).idle()
        }
    }

    /** Parks the first MediaStore join until [release]; later ones return at once. */
    private class SlowFirstJoin(private val result: (List<MediaRef>) -> List<Image>) : MediaLibraryPort {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val calls = AtomicInteger()

        override suspend fun listImages() = emptyList<Image>()

        override suspend fun enrichPickerRefs(refs: List<MediaRef>): List<Image> {
            if (calls.incrementAndGet() == 1) {
                started.complete(Unit)
                release.await()
            }
            return result(refs)
        }
    }

    private fun MainViewModel.useLibrary(library: MediaLibraryPort) {
        WatermarkSessionViewModel::class.java.getDeclaredField("mediaLibrary")
            .apply { isAccessible = true }
            .set(this, library)
    }

    private suspend fun awaitMain(what: String, condition: () -> Boolean) {
        repeat(80) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (condition()) return
            kotlinx.coroutines.delay(25)
        }
        throw AssertionError("timed out: $what")
    }

    private fun galleryImage(ref: MediaRef) = Image(0, ref, "joined", 1L, 0L)

    @Test
    fun picker_entersTheEditorBeforeSizesAndJoin_thenAddsThemWithoutTouchingFocusOrOffset() = runBlocking {
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "compressor/picker-fast").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val b = writePng(File(dir, "b.png"))
        val vm = newViewModel()
        val library = SlowFirstJoin { refs -> refs.map(::galleryImage) }
        vm.useLibrary(library)

        vm.process(Action.SystemPickerImageSelected(listOf(a, b)))
        awaitSelection(vm, listOf(a, b))
        withTimeout(2_000) { library.started.await() }
        assertEquals(LaunchScreenUiState.Editor, vm.launchScreenUiStateFlow.value.uiState)
        assertTrue("an export still waits for the import", vm.pickerImporting.value)

        // The user is faster than MediaStore.
        val second = vm.launchScreenUiStateFlow.value.selectedImageList[1]
        vm.selectImage(second.uri)
        awaitMain("focus on b") { vm.launchScreenUiStateFlow.value.curImageInfo?.uri == b.toMediaRef() }
        vm.applyOffset(second.copy(offsetX = 0.2f, offsetY = 0.7f))
        library.release.complete(Unit)
        awaitMain("import done") { !vm.pickerImporting.value }

        val after = vm.launchScreenUiStateFlow.value
        assertEquals(listOf(8 to 8, 8 to 8), after.selectedImageList.map { it.width to it.height })
        assertEquals(b.toMediaRef(), after.curImageInfo?.uri)
        assertEquals(0.2f to 0.7f, after.curImageInfo!!.let { it.offsetX to it.offsetY })
        assertTrue(after.curImageInfo === after.selectedImageList[1])
        assertEquals(listOf(a, b).map { it.toMediaRef() }, after.imageList.map { it.uri })
    }

    @Test
    fun picker_leftEditorBeforeTheSizes_isNotReopenedByThem() = runBlocking {
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "compressor/picker-left").apply { mkdirs() }
        val a = writePng(File(dir, "a.png"))
        val vm = newViewModel()
        val library = SlowFirstJoin { emptyList() }
        vm.useLibrary(library)

        vm.process(Action.SystemPickerImageSelected(listOf(a)))
        awaitSelection(vm, listOf(a))
        withTimeout(2_000) { library.started.await() }
        vm.onBackPressed()
        awaitMain("back on Launch") { vm.launchScreenUiStateFlow.value.uiState == LaunchScreenUiState.Launch }
        library.release.complete(Unit)
        awaitMain("import done") { !vm.pickerImporting.value }

        assertEquals(LaunchScreenUiState.Launch, vm.launchScreenUiStateFlow.value.uiState)
    }

    /**
     * The older pick is on screen before its MediaStore join returns, so a newer pick no longer keeps it
     * out: it replaces it (or adds to it). What must not land any more is the rest of the older import.
     */
    @Test
    fun cancelledOlderPickerImport_doesNotPublishAfterNewerPicker() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val dir = File(context.cacheDir, "compressor/picker-cancel-race").apply { mkdirs() }
        val stale = writePng(File(dir, "stale.png"))
        val latest = writePng(File(dir, "latest.png"))
        val added = writePng(File(dir, "added.png"))
        val vm = newViewModel()
        vm.userPreferences.first()
        val library = SlowFirstJoin { refs -> refs.map(::galleryImage) }
        vm.useLibrary(library)

        vm.process(Action.SystemPickerImageSelected(listOf(stale)))
        withTimeout(5_000) {
            while (!library.started.isCompleted) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(25)
            }
        }
        awaitSelection(vm, listOf(stale))
        vm.process(Action.SystemPickerImageSelected(listOf(latest)))
        awaitSelection(vm, listOf(latest))
        library.release.complete(Unit)
        awaitMain("newer import done") { !vm.pickerImporting.value }
        kotlinx.coroutines.delay(100)
        Shadows.shadowOf(Looper.getMainLooper()).idle()

        val after = vm.launchScreenUiStateFlow.value
        assertEquals(listOf(latest.toString()), after.selectedImageList.map { it.uri.value })
        assertEquals(latest.toString(), after.curImageInfo?.uri?.value)
        assertEquals(listOf(latest.toMediaRef()), after.imageList.map { it.uri })
        assertEquals(2, library.calls.get())

        vm.process(Action.SystemPickerImageSelected(listOf(added), append = true))
        awaitSelection(vm, listOf(latest, added))
        assertEquals(latest.toString(), vm.launchScreenUiStateFlow.value.curImageInfo?.uri?.value)
    }

    @Test
    fun share_dropsNonImages_andWithoutAnyImageStaysOnLaunch() = runBlocking {
        val compressor = File(RuntimeEnvironment.getApplication().cacheDir, "compressor").apply { mkdirs() }
        val image = writePng(File(compressor, "share-image.png"))
        val text = FileProvider.getUriForFile(
            RuntimeEnvironment.getApplication(),
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            File(compressor, "share-notes.txt").apply { writeText("notes") },
        )
        val vm = newViewModel()

        vm.enterEditorFromShareUris(listOf(text))
        repeat(12) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(25)
        }
        assertEquals(LaunchScreenUiState.Launch, vm.launchScreenUiStateFlow.value.uiState)
        assertFalse(vm.pickerImporting.value)

        vm.enterEditorFromShareUris(listOf(text, image))
        awaitSelection(vm, listOf(image))
        assertEquals(LaunchScreenUiState.Editor, vm.launchScreenUiStateFlow.value.uiState)
    }

    /** An app whose type lookup takes until [release]. */
    class SlowTypeProvider : ContentProvider() {
        override fun onCreate(): Boolean = true
        override fun getType(uri: Uri): String {
            asked.countDown()
            release.await(5, TimeUnit.SECONDS)
            return "image/png"
        }
        override fun query(u: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?): Int = 0
        override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?): Int = 0

        companion object {
            const val AUTHORITY = "me.rosuh.easywatermark.test.slowtype"
            var asked = CountDownLatch(1)
            var release = CountDownLatch(1)
        }
    }

    @Test
    fun slowShare_doesNotReplaceANewerShareOrPick() = runBlocking {
        Robolectric.buildContentProvider(SlowTypeProvider::class.java)
            .create(ProviderInfo().apply { authority = SlowTypeProvider.AUTHORITY })
        val dir = File(RuntimeEnvironment.getApplication().cacheDir, "compressor/share-race").apply { mkdirs() }
        val newer = writePng(File(dir, "newer.png"))
        val newerWays = listOf<Pair<String, (MainViewModel) -> Unit>>(
            "share" to { it.enterEditorFromShareUris(listOf(newer)) },
            "pick" to { it.process(Action.SystemPickerImageSelected(listOf(newer))) },
        )
        for ((way, open) in newerWays) {
            SlowTypeProvider.asked = CountDownLatch(1)
            SlowTypeProvider.release = CountDownLatch(1)
            val vm = newViewModel(way)
            vm.enterEditorFromShareUris(listOf(Uri.parse("content://${SlowTypeProvider.AUTHORITY}/older.png")))
            assertTrue(way, SlowTypeProvider.asked.await(5, TimeUnit.SECONDS))

            open(vm)
            awaitSelection(vm, listOf(newer))
            vm.applyOffset(vm.launchScreenUiStateFlow.value.selectedImageList.single().copy(offsetX = 0.2f, offsetY = 0.7f))
            SlowTypeProvider.release.countDown()
            repeat(12) {
                Shadows.shadowOf(Looper.getMainLooper()).idle()
                kotlinx.coroutines.delay(25)
            }

            val after = vm.launchScreenUiStateFlow.value
            assertEquals(way, listOf(newer.toString()), after.selectedImageList.map { it.uri.value })
            assertEquals(way, 0.2f to 0.7f, after.curImageInfo!!.let { it.offsetX to it.offsetY })
        }
    }

    @Test
    fun enterEditorFromShareUris_keepsOriginalContentUris_noShareSourcesDir_andReadable() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        val compressor = File(context.cacheDir, "compressor").apply { mkdirs() }
        val f1 = File(compressor, "share-a.png")
        val f2 = File(compressor, "share-b.png")
        val uri1 = writePng(f1, 0xFFAA0000.toInt())
        val uri2 = writePng(f2, 0xFF00AA00.toInt())
        // Dedup: same URI twice should collapse via toSet()
        val uri1Dup = Uri.parse(uri1.toString())

        val shareSources = File(context.filesDir, "share_sources")
        if (shareSources.exists()) {
            shareSources.deleteRecursively()
        }

        val vm = newViewModel()
        vm.userPreferences.first()
        vm.enterEditorFromShareUris(listOf(uri1, uri2, uri1Dup))
        // Drain Main + Default work from viewModelScope / generateImageInfoList.
        repeat(20) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            kotlinx.coroutines.delay(25)
            if (vm.launchScreenUiStateFlow.value.selectedImageList.isNotEmpty()) return@repeat
        }

        val launch = vm.launchScreenUiStateFlow.value
        val selected = launch.selectedImageList.map { it.uri.value }
        assertEquals("dedup must collapse duplicate URIs", 2, selected.size)
        assertEquals(
            listOf(uri1.toString(), uri2.toString()).toSet(),
            selected.toSet(),
        )
        // Order follows LinkedHashSet insertion from the filtered input list.
        assertEquals(uri1.toString(), selected[0])
        assertEquals(uri2.toString(), selected[1])

        assertFalse(
            "share-in must not create filesDir/share_sources copies",
            shareSources.exists() && (shareSources.listFiles()?.isNotEmpty() == true),
        )

        // Current-session decode/read via ContentResolver for each original URI.
        for (uri in listOf(uri1, uri2)) {
            val bytes = context.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
            assertTrue("content URI must remain readable: $uri", bytes.isNotEmpty())
            assertEquals(0x89.toByte(), bytes[0]) // PNG signature
        }
    }
}
