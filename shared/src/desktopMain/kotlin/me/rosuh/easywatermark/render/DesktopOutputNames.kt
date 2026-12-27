package me.rosuh.easywatermark.render

import me.rosuh.easywatermark.data.model.ImageFormat
import me.rosuh.easywatermark.data.model.MediaRef
import java.io.File

/**
 * Hands out the names of [DesktopSaveDecision.resolveUniqueOutputFile] to exports that run at the same
 * time: a name stays taken until its file exists or its export has failed, so two photos never get the
 * same one, also when they belong to different runs.
 */
internal object DesktopOutputNames {
    private data class Series(val dir: File, val format: ImageFormat)

    private val taken = HashSet<File>()

    /**
     * The names of one export run: the n-th of [photos] gets the n-th free name, however long the
     * others take. The first photo that asks for a name reserves those of all the others.
     *
     * The name of a photo that fails stays free, and the photos after it keep theirs. A retry is a run
     * of its own and starts at the first free name, so the photo then gets the place it had.
     */
    class Run(photos: List<MediaRef> = emptyList()) {
        /** Those that have not asked for a name yet. */
        private val waiting = LinkedHashSet(photos)
        private val reserved = HashMap<Series, MutableMap<MediaRef, File>>()

        /** Runs [export] with a free file in [dir] that is [photo]'s alone. */
        fun <T> withName(photo: MediaRef, dir: File, format: ImageFormat, export: (File) -> T): T {
            val target = take(photo, Series(dir.absoluteFile, format))
            try {
                return export(target)
            } finally {
                synchronized(taken) { taken -= target }
            }
        }

        /** Gives back what nobody asked for. A photo that still does gets the next free name. */
        fun end() = synchronized(taken) {
            waiting.clear()
            reserved.values.forEach { taken -= it.values }
            reserved.clear()
        }

        private fun take(photo: MediaRef, series: Series): File = synchronized(taken) {
            val names = reserved.getOrPut(series) {
                waiting.zip(freeNames(series).take(waiting.size).toList()).toMap(HashMap()).also { taken += it.values }
            }
            waiting -= photo
            val own = names.remove(photo)
            if (own != null && !own.exists()) return own
            // Not one of the run's photos, or somebody else made a file of that name meanwhile.
            if (own != null) taken -= own
            freeNames(series).first().also { taken += it }
        }
    }

    private fun freeNames(series: Series): Sequence<File> = generateSequence(0) { it + 1 }
        .map { DesktopSaveDecision.outputFile(series.dir, series.format, it) }
        .filter { it !in taken && !it.exists() }
}
