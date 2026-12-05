package me.rosuh.cmonet

import android.content.Context
import com.google.android.material.color.DynamicColors

/**
 * Wallpaper Material You gate (ADR-0027).
 *
 * Availability = system [DynamicColors.isDynamicColorAvailable] **and** user
 * **follow wallpaper** preference. No OEM manufacturer allowlist.
 *
 * Preference storage: new key [KEY_FOLLOW_WALLPAPER]. Unset means **off** (owner's
 * decision, 2026-11-30): a fresh install, and an upgrader who never touched the
 * switch, start without wallpaper colours. A choice the user made is kept: an
 * explicit [KEY_FOLLOW_WALLPAPER] wins, and the legacy "force past OEM" switch
 * [KEY_DYNAMIC_COLOR_FORCE] = true (an explicit opt-in on an old build) is carried
 * over once as follow = true. Legacy force = false was only that switch's default,
 * so it says nothing and leaves the new default.
 */
class MonetManufacturer(
    context: Context
) : IMonetManufacturer {
    private val sp: IStorage = SimpleSp(context)

    private var followWallpaperCached: Boolean = readFollowWallpaper(sp)

    override fun isDynamicColorAvailable(): Boolean =
        resolveWallpaperDynamicAvailable(
            systemDynamicAvailable = DynamicColors.isDynamicColorAvailable(),
            followWallpaper = followWallpaperCached,
        )

    override fun isFollowWallpaper(): Boolean = followWallpaperCached

    override fun setFollowWallpaper(enabled: Boolean) {
        sp.save(KEY_FOLLOW_WALLPAPER, enabled)
        followWallpaperCached = enabled
    }

    @Deprecated("Use isFollowWallpaper", ReplaceWith("isFollowWallpaper()"))
    override fun isForceSupport(): Boolean = isFollowWallpaper()

    @Deprecated("Use setFollowWallpaper", ReplaceWith("setFollowWallpaper(supported)"))
    override fun setForceSupport(supported: Boolean) = setFollowWallpaper(supported)

    companion object {
        private const val KEY_FOLLOW_WALLPAPER = "follow_wallpaper"
        /** Legacy About "force past OEM" flag — migration only. */
        private const val KEY_DYNAMIC_COLOR_FORCE = "dynamic_color_force"

        /**
         * Pure availability rule (unit-testable without DynamicColors).
         */
        fun resolveWallpaperDynamicAvailable(
            systemDynamicAvailable: Boolean,
            followWallpaper: Boolean,
        ): Boolean = systemDynamicAvailable && followWallpaper

        /** The follow-wallpaper preference [sp] holds, migrating the legacy opt-in once (see the class KDoc). */
        internal fun readFollowWallpaper(sp: IStorage): Boolean {
            // New key wins when present (including explicit false and explicit true).
            if (sp.contains(KEY_FOLLOW_WALLPAPER)) {
                return sp.getValue(KEY_FOLLOW_WALLPAPER, DEFAULT_FOLLOW_WALLPAPER)
            }
            // Legacy force=true → user wanted wallpaper MY on non-allowlisted OEM.
            if (sp.getValue(KEY_DYNAMIC_COLOR_FORCE, false)) {
                sp.save(KEY_FOLLOW_WALLPAPER, true)
                return true
            }
            // Product default (owner, 2026-11-30): do not follow the wallpaper until the user turns it on.
            return DEFAULT_FOLLOW_WALLPAPER
        }

        /** What an unset follow-wallpaper preference means. */
        internal const val DEFAULT_FOLLOW_WALLPAPER = false
    }
}
