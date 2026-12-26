package me.rosuh.easywatermark.font

/**
 * Presentation sanitizer for import failures. User-visible text must not include
 * original directory paths or SAF/content URIs (ADR-0035 / font-panel UI plan).
 */
object FontImportFailureText {
    const val GENERIC_SOURCE: String = "import"

    fun isUnsafeSource(fileName: String): Boolean {
        val n = fileName.trim()
        if (n.isEmpty()) return true
        val lower = n.lowercase()
        return lower == GENERIC_SOURCE ||
            lower.startsWith("content:") ||
            lower.startsWith("file:") ||
            "://" in n ||
            n.startsWith("/") ||
            lower.contains("documents/tree") ||
            "%3a" in lower
    }

    fun visibleFileName(fileName: String): String =
        if (isUnsafeSource(fileName)) GENERIC_SOURCE else fileName

    /** One failed file: its name (or [localizedSource] when the name is no file name) and the worded reason. */
    fun visibleLine(fileName: String, localizedReason: String, localizedSource: String): String {
        val name = if (isUnsafeSource(fileName)) localizedSource else fileName
        return "$name: $localizedReason"
    }

    /** The folder itself could not be read. Its exception may hold a SAF URI, so nothing of it is kept. */
    fun sourceFailure(): FontImportFailure =
        FontImportFailure(GENERIC_SOURCE, FontImportFailureReason.Unreadable)
}
