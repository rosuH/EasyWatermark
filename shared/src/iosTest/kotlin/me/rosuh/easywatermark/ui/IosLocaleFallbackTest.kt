package me.rosuh.easywatermark.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import me.rosuh.easywatermark.shared.generated.resources.Res
import me.rosuh.easywatermark.shared.generated.resources.action_pick
import platform.Foundation.NSArgumentDomain
import platform.Foundation.NSUserDefaults

/** iOS language tags, which carry a script (`zh-Hans-HK`), against the generated fallback folders. */
class IosLocaleFallbackTest {

    @Test
    fun preferred_language_picks_the_translation() {
        val expected = mapOf(
            "zh-Hans" to "选择图片",
            "zh-Hans-CN" to "选择图片",
            "zh-Hans-SG" to "选择图片",
            "zh-Hans-HK" to "选择图片",
            "zh-Hant" to "選擇圖片",
            "zh-Hant-TW" to "選擇圖片",
            "zh-Hant-HK" to "選擇圖片",
            "zh-HK" to "選擇圖片",
            "zh-MO" to "選擇圖片",
            "de" to "Bilder auswählen",
            "de-AT" to "Bilder auswählen",
            "nb" to "Velg bilder",
            "nb-NO" to "Velg bilder",
            "en-GB" to "Choose images",
        )
        assertEquals(expected, expected.mapValues { (tag, _) -> withLanguage(tag) { sharedString(Res.string.action_pick) } })
    }

    /** Replaces the launch arguments: the test task passes `-AppleLanguages (en)`, which wins over stored defaults. */
    private fun <T> withLanguage(tag: String, block: () -> T): T {
        val defaults = NSUserDefaults.standardUserDefaults
        val arguments = defaults.volatileDomainForName(NSArgumentDomain)
        try {
            defaults.replaceArguments(arguments + ("AppleLanguages" to listOf(tag)))
            return block()
        } finally {
            defaults.replaceArguments(arguments)
        }
    }

    private fun NSUserDefaults.replaceArguments(arguments: Map<Any?, *>) {
        removeVolatileDomainForName(NSArgumentDomain)
        setVolatileDomain(arguments, NSArgumentDomain)
    }
}
