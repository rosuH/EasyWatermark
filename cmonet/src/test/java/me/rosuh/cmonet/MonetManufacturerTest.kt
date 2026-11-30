package me.rosuh.cmonet

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Structural proof for ADR-0027 wallpaper gate: availability is system ∧ follow-wallpaper.
 * No OEM manufacturer set is consulted.
 */
class MonetManufacturerTest {
    @Test
    fun available_whenSystemYesAndFollowYes() {
        assertTrue(
            MonetManufacturer.resolveWallpaperDynamicAvailable(
                systemDynamicAvailable = true,
                followWallpaper = true,
            ),
        )
    }

    @Test
    fun unavailable_whenFollowOffEvenIfSystemYes() {
        assertFalse(
            MonetManufacturer.resolveWallpaperDynamicAvailable(
                systemDynamicAvailable = true,
                followWallpaper = false,
            ),
        )
    }

    /** Owner's decision (2026-11-30): unset = off, so a fresh install does not follow the wallpaper. */
    @Test
    fun freshInstall_doesNotFollowTheWallpaper_andWritesNothing() {
        val sp = FakeStorage()
        assertFalse(MonetManufacturer.readFollowWallpaper(sp))
        assertFalse(sp.contains("follow_wallpaper"))
    }

    @Test
    fun aChoiceTheUserMade_isKept() {
        assertTrue(MonetManufacturer.readFollowWallpaper(FakeStorage(mutableMapOf("follow_wallpaper" to true))))
        assertFalse(MonetManufacturer.readFollowWallpaper(FakeStorage(mutableMapOf("follow_wallpaper" to false))))
        // The explicit key wins over the legacy switch either way.
        assertFalse(
            MonetManufacturer.readFollowWallpaper(FakeStorage(mutableMapOf("follow_wallpaper" to false, "dynamic_color_force" to true))),
        )
    }

    @Test
    fun legacyForceOn_isAnOptIn_carriedOverOnce_legacyForceOffIsTheNewDefault() {
        val forced = FakeStorage(mutableMapOf("dynamic_color_force" to true))
        assertTrue(MonetManufacturer.readFollowWallpaper(forced))
        assertEquals(true, forced.values["follow_wallpaper"])
        assertFalse(MonetManufacturer.readFollowWallpaper(FakeStorage(mutableMapOf("dynamic_color_force" to false))))
    }

    private class FakeStorage(val values: MutableMap<String, Any?> = mutableMapOf()) : IStorage {
        override fun <T> save(key: String, value: T) {
            values[key] = value
        }

        @Suppress("UNCHECKED_CAST")
        override fun <T> getValue(key: String, defaultValue: T): T = (values[key] ?: defaultValue) as T

        override fun contains(key: String): Boolean = key in values
    }

    @Test
    fun unavailable_whenSystemNoEvenIfFollowYes() {
        assertFalse(
            MonetManufacturer.resolveWallpaperDynamicAvailable(
                systemDynamicAvailable = false,
                followWallpaper = true,
            ),
        )
    }
}
