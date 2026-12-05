package me.rosuh.easywatermark.platform

/**
 * Platform gate for the **wallpaper** accent only (ADR-0007, narrowed by ADR-0027 and its
 * amendment A2: the wallpaper colour replaces the accent group, not the whole scheme).
 *
 * Android implements via `:cmonet` / Material `DynamicColors`. Other platforms have no
 * implementation: no wallpaper colour on iOS or Desktop.
 */
interface DynamicColorCapability {
    /**
     * True when the wallpaper accent should apply now: [isSystemSupported] ∧
     * [isFollowWallpaper].
     */
    fun isAvailable(): Boolean

    /**
     * True when the system offers dynamic colour at all (Android 12+ with dynamic colour
     * available), whatever the preference. Decides whether the About switch is shown
     * (ADR-0027-A3).
     */
    fun isSystemSupported(): Boolean

    /** User preference: follow the system wallpaper colour. Default true on Android. */
    fun isFollowWallpaper(): Boolean

    fun setFollowWallpaper(enabled: Boolean)

    /** @deprecated Prefer [isFollowWallpaper]. */
    @Deprecated("Use isFollowWallpaper", ReplaceWith("isFollowWallpaper()"))
    fun isForcedSupport(): Boolean = isFollowWallpaper()

    /** @deprecated Prefer [setFollowWallpaper]. */
    @Deprecated("Use setFollowWallpaper", ReplaceWith("setFollowWallpaper(enabled)"))
    fun setForcedSupport(enabled: Boolean) = setFollowWallpaper(enabled)
}
