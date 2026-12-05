package me.rosuh.easywatermark.font

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle as ComposeFontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.platform.SystemFont
import androidx.compose.ui.text.platform.Typeface
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.rosuh.easywatermark.data.model.TextTypeface
import me.rosuh.easywatermark.data.model.WatermarkFontRef
import okio.FileSystem
import okio.Path.Companion.toPath
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import platform.Foundation.NSDocumentDirectory
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileType
import platform.Foundation.NSFileTypeDirectory
import platform.Foundation.NSFileTypeSymbolicLink
import platform.Foundation.NSURL
import platform.Foundation.NSUserDomainMask
import platform.Foundation.dataWithContentsOfFile
import platform.UIKit.UIFont

@OptIn(ExperimentalForeignApi::class)
class IosWatermarkFontAccess(
    rootPath: String = defaultFontsRoot(),
    private val limits: FontImportLimits = FontImportLimits.Default,
) : WatermarkFontAccess {

    private val store = WatermarkFontStore(
        fileSystem = FileSystem.SYSTEM,
        root = rootPath.toPath(),
        limits = limits,
    )
    private val importMutex = Mutex()
    private val resolveMutex = Mutex()
    private val resolveCache = mutableMapOf<String, FontResolution>()

    override fun recoverOrphans() {
        store.recoverOrphans()
    }

    override suspend fun listSystemFonts(): List<FontEntry> = withContext(Dispatchers.Default) {
        val mgr = FontMgr.default
        val names = UIFont.familyNames.map { it.toString() }
        names.mapNotNull { family ->
            val typeface = mgr.matchFamilyStyle(family, FontStyle.NORMAL) ?: return@mapNotNull null
            typeface.close()
            FontEntry(
                ref = WatermarkFontRef.System(PLATFORM, family),
                displayName = family,
            )
        }.sortedBy { it.displayName.lowercase() }
    }

    override suspend fun listImportedFonts(): List<FontEntry> = withContext(Dispatchers.Default) {
        store.listImported()
    }

    override suspend fun resolve(ref: WatermarkFontRef): FontResolution = withContext(Dispatchers.Default) {
        when (ref) {
            WatermarkFontRef.Default -> FontResolution.Success(
                family = FontFamily.Default,
                supportedStyles = FontStyleCapability.All,
                displayName = "System default",
            )
            WatermarkFontRef.Unavailable -> FontResolution.Failure(
                reason = "Saved font is missing or unreadable",
                ref = ref,
            )
            is WatermarkFontRef.System,
            is WatermarkFontRef.Imported,
            -> {
                val cacheKey = ref.fingerprint()
                resolveMutex.withLock { resolveCache[cacheKey] }?.let { return@withContext it }
                val resolved = when (ref) {
                    is WatermarkFontRef.System -> resolveSystem(ref)
                    is WatermarkFontRef.Imported -> resolveImported(ref)
                    else -> FontResolution.Failure("Unsupported font", ref)
                }
                if (resolved is FontResolution.Success) {
                    resolveMutex.withLock { resolveCache[cacheKey] = resolved }
                }
                resolved
            }
        }
    }

    suspend fun importDirectory(path: String, cancelled: () -> Boolean = { false }): FontImportResult {
        return importMutex.withLock {
            withContext(Dispatchers.Default) {
                try {
                    val enumeration = collectFontFiles(path, cancelled)
                    WatermarkFontImporter.importEnumerated(
                        store = store,
                        enumeration = enumeration,
                        limits = limits,
                        validate = ::validateImported,
                        cancelled = cancelled,
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    FontImportResult(
                        added = 0,
                        duplicates = 0,
                        failed = listOf(
                            FontImportFailure(
                                path.substringAfterLast('/').ifBlank { path },
                                e.message?.takeIf { it.isNotBlank() } ?: "Import failed",
                            ),
                        ),
                    )
                }
            }
        }
    }

    // SystemFont is @ExperimentalTextApi in Compose 1.12: the one way to name a system face by family,
    // weight and slant (a skia Typeface family holds one face; system faces have no bytes to load).
    @OptIn(ExperimentalTextApi::class)
    private fun resolveSystem(ref: WatermarkFontRef.System): FontResolution {
        if (ref.platform != PLATFORM) {
            return FontResolution.Failure("Font belongs to another platform", ref)
        }
        val mgr = FontMgr.default
        val typeface = mgr.matchFamilyStyle(ref.key, FontStyle.NORMAL)
            ?: return FontResolution.Failure("System font is unavailable", ref)
        // A system family is one list entry, but it may have several real faces (Galvji: Regular and
        // Bold; Georgia: all four). Offer every face it has and let the text pipeline reach each one
        // by weight and slant through the system font manager. Only real faces: Compose Native does
        // not synthesize bold or italic, so a style without its face is not offered (ADR-0035).
        val faces = systemFaces(mgr, ref.key)
        if (faces.size > 1) {
            typeface.close()
            return FontResolution.Success(
                family = FontFamily(faces.map { SystemFont(ref.key, it.composeWeight(), it.composeStyle()) }),
                supportedStyles = FontStyleCapability(faces),
                displayName = ref.key,
            )
        }
        return FontResolution.Success(
            family = FontFamily(Typeface(typeface, ref.key)),
            supportedStyles = capabilityOf(typeface),
            displayName = ref.key,
        )
    }

    /**
     * The [TextTypeface] styles [family] has a face of its own for: the system font manager's best
     * match for the style really is that weight and slant (a family without a bold face answers a
     * bold request with its regular one, which does not count).
     */
    private fun systemFaces(mgr: FontMgr, family: String): Set<TextTypeface> =
        listOf(TextTypeface.Normal, TextTypeface.Bold, TextTypeface.Italic, TextTypeface.BoldItalic).filter { style ->
            val face = mgr.matchFamilyStyle(family, style.skiaStyle()) ?: return@filter false
            val real = capabilityOf(face).supports(style)
            face.close()
            real
        }.toSet()

    private fun TextTypeface.skiaStyle(): FontStyle = when (this) {
        TextTypeface.Normal -> FontStyle.NORMAL
        TextTypeface.Bold -> FontStyle.BOLD
        TextTypeface.Italic -> FontStyle.ITALIC
        TextTypeface.BoldItalic -> FontStyle.BOLD_ITALIC
    }

    private fun TextTypeface.composeWeight(): FontWeight =
        if (this == TextTypeface.Bold || this == TextTypeface.BoldItalic) FontWeight.Bold else FontWeight.Normal

    private fun TextTypeface.composeStyle(): ComposeFontStyle =
        if (this == TextTypeface.Italic || this == TextTypeface.BoldItalic) ComposeFontStyle.Italic else ComposeFontStyle.Normal

    private fun resolveImported(ref: WatermarkFontRef.Imported): FontResolution {
        val bytes = store.readFontBytes(ref.sha256)
            ?: return FontResolution.Failure("Imported font is missing", ref)
        val skia = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
            ?: return FontResolution.Failure("Imported font could not be loaded", ref)
        skia.close()
        val font = Font(identity = "imported:${ref.sha256}", data = bytes)
        val meta = store.metadata(ref.sha256)
        return FontResolution.Success(
            family = FontFamily(font),
            supportedStyles = capabilityFromBytes(bytes),
            displayName = meta?.displayName ?: ref.sha256.take(8),
        )
    }

    private fun validateImported(bytes: ByteArray, extension: String): ValidatedImportedFont {
        val typeface = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
            ?: error("Font could not be loaded")
        val name = typeface.familyName.ifBlank { "Imported font" }
        val capability = capabilityOf(typeface)
        typeface.close()
        return ValidatedImportedFont(displayName = name, capability = capability)
    }

    private fun capabilityFromBytes(bytes: ByteArray): FontStyleCapability {
        val typeface = FontMgr.default.makeFromData(Data.makeFromBytes(bytes))
            ?: return FontStyleCapability.NormalOnly
        val cap = capabilityOf(typeface)
        typeface.close()
        return cap
    }

    private fun capabilityOf(typeface: org.jetbrains.skia.Typeface): FontStyleCapability {
        val style = typeface.fontStyle
        val bold = style.weight >= 600
        val italic = style.slant != org.jetbrains.skia.FontSlant.UPRIGHT
        return FontStyleCapability.ofFace(bold, italic)
    }

    private fun collectFontFiles(
        rootPath: String,
        cancelled: () -> Boolean,
    ): FontEnumerationResult {
        val budget = FontScanBudget(limits, cancelled)
        val fm = NSFileManager.defaultManager
        val rootCanon = (NSURL.fileURLWithPath(rootPath).URLByStandardizingPath?.path ?: rootPath).trimEnd('/')
        val visited = HashSet<String>()
        fun walk(dir: String) {
            if (!budget.canContinue()) return
            val dirCanon = (NSURL.fileURLWithPath(dir).URLByStandardizingPath?.path ?: dir).trimEnd('/')
            if (!FontDirectorySafety.isCanonicalInside(rootCanon, dirCanon)) return
            if (!visited.add(dirCanon)) return
            val children = fm.contentsOfDirectoryAtPath(dir, error = null) ?: return
            for (child in children) {
                if (!budget.onVisit()) return
                val name = child.toString()
                val path = "$dir/$name"
                val attrs = fm.attributesOfItemAtPath(path, error = null)
                val type = attrs?.get(NSFileType) as? String
                if (type == NSFileTypeSymbolicLink) continue
                if (type == NSFileTypeDirectory) {
                    walk(path)
                } else if (WatermarkFontStore.isFontFileName(name)) {
                    val fileCanon = (NSURL.fileURLWithPath(path).URLByStandardizingPath?.path ?: path)
                    if (!FontDirectorySafety.isCanonicalInside(rootCanon, fileCanon)) continue
                    val size = (attrs?.get(platform.Foundation.NSFileSize) as? Number)?.toLong()
                    budget.offerCandidate(
                        FontImportCandidate(
                            fileName = name,
                            sizeBytes = size,
                            openSource = { FileSystem.SYSTEM.source(fileCanon.toPath()) },
                        ),
                    )
                }
            }
        }
        walk(rootCanon)
        return budget.snapshot()
    }

    companion object {
        const val PLATFORM: String = "ios"

        fun defaultFontsRoot(): String {
            val documentDirectory: NSURL? = NSFileManager.defaultManager.URLForDirectory(
                directory = NSDocumentDirectory,
                inDomain = NSUserDomainMask,
                appropriateForURL = null,
                create = true,
                error = null,
            )
            val base = requireNotNull(documentDirectory?.path)
            return "$base/${WatermarkFontStore.DIR_NAME}"
        }
    }
}
