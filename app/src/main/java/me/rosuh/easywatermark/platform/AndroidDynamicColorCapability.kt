package me.rosuh.easywatermark.platform

import com.google.android.material.color.DynamicColors
import me.rosuh.cmonet.CMonet

/**
 * Android [DynamicColorCapability] — wallpaper accent via `:cmonet` (ADR-0027).
 * No OEM allowlist; follow-wallpaper preference (legacy `dynamic_color_force` migration in cmonet).
 */
class AndroidDynamicColorCapability : DynamicColorCapability {
    override fun isAvailable(): Boolean = CMonet.isDynamicColorAvailable()

    // The same system query cmonet combines with the preference in isDynamicColorAvailable().
    override fun isSystemSupported(): Boolean = DynamicColors.isDynamicColorAvailable()

    override fun isFollowWallpaper(): Boolean = CMonet.isFollowWallpaper()

    override fun setFollowWallpaper(enabled: Boolean) {
        CMonet.setFollowWallpaper(enabled)
    }
}
