package me.rosuh.easywatermark.ui.about

/**
 * Where About's rows go, the same on every platform. The rating row's target is the one platform
 * difference (store app on Android and iOS, the project page on Desktop) and comes from the host.
 */
object AboutLinks {
    const val RELEASES = "https://github.com/rosuH/EasyWatermark/releases/"
    const val ISSUES = "https://github.com/rosuH/EasyWatermark/issues/new"
    const val PRIVACY_ZH = "https://github.com/rosuH/EasyWatermark/blob/master/PrivacyPolicy_zh-CN.md"
    const val PRIVACY_EN = "https://github.com/rosuH/EasyWatermark/blob/master/PrivacyPolicy.md"
    const val DEVELOPER = "https://github.com/rosuH"
    const val DESIGNER = "https://tovi.fun/"

    /**
     * ADR-0046-D2: one privacy row that opens the policy in the UI language. The policy exists in
     * Chinese and English; every Chinese UI (zh-CN, zh-TW) gets the Chinese one, the rest English.
     */
    fun privacyPolicy(language: String): String =
        if (language.equals("zh", ignoreCase = true)) PRIVACY_ZH else PRIVACY_EN
}
