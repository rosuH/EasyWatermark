@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package me.rosuh.easywatermark.session

import kotlin.concurrent.Volatile
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID

/**
 * The temporary folder iOS share-without-saving outputs live in (ADR-0048): `tmp/ewm_share/`.
 * Nothing here is ever written to Photos; the files exist only to be handed to one
 * `UIActivityViewController`.
 *
 * iOS reports when the activity controller is done (unlike Android), so the files the sheet was
 * given are removed then ([delete]). Leftovers of a process that was killed with a sheet open, or of
 * a sheet that never showed, go at the next process start ([sweep] via [IosShareExportRouting]) or
 * before the next share run.
 */
internal class IosShareExportFiles(
    /** Folder path ending in `/`. Tests pass their own folder. */
    val dirPath: String = NSTemporaryDirectory().trimEnd('/') + "/" + DIR_NAME + "/",
) {
    init {
        require(dirPath.endsWith("/")) { "dirPath must end with '/': $dirPath" }
    }

    /** A new output path `ewm_<uuid>.<extension>` in [dirPath] (the folder is created if missing). */
    fun newPath(extension: String): String {
        NSFileManager.defaultManager.createDirectoryAtPath(
            dirPath,
            withIntermediateDirectories = true,
            attributes = null,
            error = null,
        )
        return dirPath + FILE_PREFIX + NSUUID().UUIDString + "." + extension
    }

    /** True only for a file directly in [dirPath]: the one place [delete] and [sweep] may remove. */
    fun owns(path: String): Boolean {
        if (!path.startsWith(dirPath)) return false
        val name = path.removePrefix(dirPath)
        return name.isNotEmpty() && !name.contains('/')
    }

    fun exists(path: String): Boolean = NSFileManager.defaultManager.fileExistsAtPath(path)

    /**
     * Removes the share outputs among [paths] (any other path, e.g. a gallery export's `ewm_out_*`,
     * is left alone). Returns how many went.
     */
    fun delete(paths: Collection<String>): Int {
        var removed = 0
        for (path in paths.toSet()) {
            if (!owns(path)) continue
            if (NSFileManager.defaultManager.removeItemAtPath(path, null)) removed++
        }
        return removed
    }

    /** Removes every file in [dirPath] except [keep] (the batch's current outputs). */
    fun sweep(keep: Set<String> = emptySet()): Int {
        val names = NSFileManager.defaultManager.contentsOfDirectoryAtPath(dirPath, null)
            ?.filterIsInstance<String>()
            ?: return 0
        return delete(names.map { dirPath + it }.filter { it !in keep })
    }

    companion object {
        const val DIR_NAME = "ewm_share"
        const val FILE_PREFIX = "ewm_"
    }
}

/**
 * Process-wide routing of the production [IosExportPipelinePort] (ADR-0048): the host sets [target]
 * before each export run; the port reads it per photo and writes share runs into [files].
 */
internal object IosShareExportRouting {
    val files: IosShareExportFiles = IosShareExportFiles()

    @Volatile
    var target: ExportTarget = ExportTarget.Gallery

    private var swept = false

    /**
     * Removes share outputs an earlier process left (killed with a sheet open). Called once from the
     * process's services, before any export of this process can have written one.
     */
    fun sweepLeftoversOnce() {
        if (swept) return
        swept = true
        runCatching { files.sweep() }
    }
}
