package me.rosuh.easywatermark.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ADR-0042-D3: the colour set is chosen per screen, not per process. Every product screen
// (Launch, the editor and everything opened inside it, About, Open source licences, the Android
// in-app gallery, Android recovery mode, the iOS faster-preview explanation) declares
// [EwmColorMode.Dark], whatever the system setting (owner's decision, amending D3's earlier
// "the other screens follow the system"). [EwmColorMode.FollowSystem], the light set and the
// per-screen resolution stay so a screen can follow the system again by changing its declared
// mode. Each screen entry wraps its root in [EwmScreenTheme] with its mode; the root [AppTheme]
// only supplies what the resolution needs.

/** How a screen picks its colour set. */
enum class EwmColorMode {
    /** Always the dark set (the editor and everything opened inside it). */
    Dark,

    /** The dark set when the system is dark, the light set otherwise. */
    FollowSystem,
}

/**
 * Android wallpaper colour as the host reads it (ADR-0027-A2). [darkPrimary] is the system
 * dynamic dark scheme's primary: it becomes `accent` (with `on-accent` and the hover / pressed
 * shades) in both sets and the dark set's `accent-text`. [lightPrimary] is the light scheme's
 * primary and starts the light set's `accent-text`.
 */
@Immutable
data class EwmWallpaperSeed(val darkPrimary: Color, val lightPrimary: Color)

/**
 * Whether the system appearance is dark. Each host's root [AppTheme] provides it from the
 * platform; tests override it. The default (dark) covers subtrees outside a root entry.
 */
val LocalEwmSystemIsDark = compositionLocalOf { true }

/** Wallpaper seed, or null (no dynamic colour: iOS, Desktop, Android with follow-wallpaper off). */
val LocalEwmWallpaperSeed = compositionLocalOf<EwmWallpaperSeed?> { null }

/** The colour set a screen in [mode] draws with. Pure: pinned by `EwmScreenThemeTest`. */
fun resolveEwmColors(
    mode: EwmColorMode,
    systemIsDark: Boolean,
    seed: EwmWallpaperSeed? = null,
): EwmColors {
    val dark = mode == EwmColorMode.Dark || systemIsDark
    val base = if (dark) EwmDarkColors else EwmLightColors
    if (seed == null) return base
    return WallpaperAccent.colorsFor(
        seed = seed.darkPrimary,
        base = base,
        textSeed = if (dark) seed.darkPrimary else seed.lightPrimary,
    )
}

/**
 * Where a screen reports the ground (`stage`) it paints, so the product shell can keep each
 * page's own ground under it during a page swap (guide 01: no transition colour). Only the
 * outermost [EwmScreenTheme] of a page reports; it clears the sink for its subtree.
 */
internal fun interface ScreenGroundSink {
    fun report(stage: Color)
}

internal val LocalScreenGroundSink = staticCompositionLocalOf<ScreenGroundSink?> { null }

/**
 * A screen's colour mode. Resolves the colour set from [mode], the system appearance
 * ([LocalEwmSystemIsDark]) and the wallpaper seed ([LocalEwmWallpaperSeed]); keeps the type and
 * density of the enclosing theme; reports the resolved set to the [SystemChromeController] while
 * composed (system bars, iOS appearance, the Desktop window follow the screen on top) and its
 * ground to the product shell.
 *
 * A switch between sets is a hard cut: nothing animates the colours (guide 01).
 */
@Composable
fun EwmScreenTheme(
    mode: EwmColorMode,
    content: @Composable () -> Unit,
) {
    val systemIsDark = LocalEwmSystemIsDark.current
    val seed = LocalEwmWallpaperSeed.current
    val colors = remember(mode, systemIsDark, seed) { resolveEwmColors(mode, systemIsDark, seed) }
    val chrome = remember(mode, colors) { ScreenChrome.of(mode, colors) }

    LocalSystemChromeController.current?.let { controller ->
        val report = remember(controller) { ChromeReport() }
        DisposableEffect(controller) {
            report.entry = controller.enter(chrome)
            onDispose {
                report.entry?.leave()
                report.entry = null
            }
        }
        SideEffect { report.entry?.update(chrome) }
    }
    LocalScreenGroundSink.current?.let { sink ->
        SideEffect { sink.report(colors.stage) }
    }

    val colorScheme = remember(colors) { ewmColorScheme(colors) }
    CompositionLocalProvider(
        LocalEwmColors provides colors,
        LocalEwmShadow provides ewmShadowsFor(colors),
        LocalScreenGroundSink provides null,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MaterialTheme.typography,
            shapes = MaterialTheme.shapes,
            content = content,
        )
    }
}

private class ChromeReport {
    var entry: SystemChromeController.Entry? = null
}
