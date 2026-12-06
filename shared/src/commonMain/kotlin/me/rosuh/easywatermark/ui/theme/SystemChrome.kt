package me.rosuh.easywatermark.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ADR-0042-D4: system chrome (Android status and navigation bar icons, the iOS window
// appearance and status bar, the Desktop window background and title band) follows the screen
// on top, not the process. Screens report through [EwmScreenTheme]; each host implements
// [SystemChromeHost] and hands it to its root [AppTheme].

/** What a host needs to style system chrome for one screen. */
@Immutable
data class ScreenChrome(
    /** The screen's declared mode: iOS leaves the appearance to the system for FollowSystem. */
    val mode: EwmColorMode,
    /** The resolved set is the dark one: light system-bar icons. */
    val isDark: Boolean,
    /** The resolved set's `stage`: Desktop window background and title band. */
    val stage: Color,
) {
    companion object {
        /** Before any screen has composed, and for anything outside a screen: the root's set. */
        val Default = ScreenChrome(EwmColorMode.Dark, isDark = true, stage = EwmDarkColors.stage)

        fun of(mode: EwmColorMode, colors: EwmColors): ScreenChrome =
            ScreenChrome(mode, isDark = !colors.isLightSet(), stage = colors.stage)
    }
}

/** Platform side of [SystemChromeController]: applies the chrome of the screen on top. */
fun interface SystemChromeHost {
    fun apply(chrome: ScreenChrome)
}

/**
 * Stack of the screens currently composed, in the order they entered the composition. The last
 * one that is still present is on top: an overlay (About over Launch, a dialog) wins while it is
 * composed, exit animation included, and the screen under it is on top again once it leaves.
 * Main thread only, like the composition that drives it.
 */
@Stable
class SystemChromeController {
    private val entries = mutableStateListOf<Entry>()

    /** Chrome of the screen on top, or [ScreenChrome.Default] when no screen is composed. */
    val top: ScreenChrome
        get() = entries.lastOrNull()?.chrome ?: ScreenChrome.Default

    /** Screens currently reporting. */
    val size: Int
        get() = entries.size

    /** Adds a screen on top; it stays at this position when its chrome changes. */
    fun enter(chrome: ScreenChrome): Entry = Entry(chrome).also { entries.add(it) }

    inner class Entry internal constructor(initial: ScreenChrome) {
        var chrome: ScreenChrome by mutableStateOf(initial)
            private set

        fun update(chrome: ScreenChrome) {
            this.chrome = chrome
        }

        fun leave() {
            entries.remove(this)
        }
    }
}

/** Controller of the enclosing root [AppTheme]; null outside one (screens then report nothing). */
val LocalSystemChromeController = staticCompositionLocalOf<SystemChromeController?> { null }

/** Applies [SystemChromeController.top] through [host] whenever it changes. */
@Composable
internal fun ApplySystemChrome(controller: SystemChromeController, host: SystemChromeHost) {
    val top = controller.top
    DisposableEffect(host, top) {
        host.apply(top)
        onDispose { }
    }
}
