# ADR-0032: Android splash then Launch fade are serial; iOS launch matches first-screen fill

**Status:** Accepted (owner 2026-08-26; iPhone 16 Pro Launch fill witness). **Amended 2026-09-13:** Android handshake reverted; **amended 2026-12-06** (UI refresh amendment of 2026-11-29, accepted by the owner).  
**Context slice:** Cold start / system launch chrome vs process-first Launch reveal  
**Related:** ADR-0023, I3 MotionPolicy  
**Hub:** [cold-launch knowledge](https://github.com/rosuH/EasyWatermark/blob/dae43630/docs/superpowers/research/2026-08-26-cold-launch-knowledge.md) (historical; Android hold is no longer product code)

## Context

Android 12+ shows a system `SplashScreen` (launcher icon) until first draw. Shared
`ColdLaunchReveal` fade+scale (`shellShortMs`, 240ms Full) used to start at first
`ProductShellHost` composition — parallel with splash dismiss. Debug builds often
finished the fade under the icon; release builds could show icon then fade, or a
late pop. There was no handshake.

iOS `UILaunchScreen` was an invalid nested empty dict, so the system used
`systemBackground` (not product olive). Compose then faded from `#262611`.

Desktop has no system splash; process-first fade stays as-is.

Lab numbers (emulator, 2026-08-25, drop first of 8): Android debug TTID p50 760 ms;
Android release TTID p50 168 ms. The user-facing Android release path was not a
1–2 s Koin/DataStore wait. The product bug was two clocks, plus iOS launch fill
mismatch. See the hub.

## Decision

1. **Android (2026-09-13):** first Compose frame is opaque Launch. No
   `installSplashScreen`, keep condition, exit listener, or host hold. The OS may
   still show a system splash until first draw. Starting-window /
   `windowSplashScreenBackground` stay olive `#262611`.
2. **iOS:** launch screen fill is `#262611` (`LaunchBackground` / `DesignEditorBg`).
   No icon. Fade stays process-first (no splash handshake).
3. **Desktop:** process-first fade. No Android splash APIs.
4. Do not retarget `md_theme_dark_background` (`#1D1B16`). No LaunchView springs.
   No branded iOS icon launch screen. Do not fade Android Launch from alpha 0.

The 2026-08-26 handshake (hold splash until `first_screen`, `remove()`, then 240 ms
fade) is withdrawn. It could leave Launch at alpha 0 when the exit listener never
ran (#431).

## Consequences

- **Positive:** iOS first paint matches the product fill. Owner confirmed the iOS path
  feels much faster on device (olive from the first pixel). Android launch matches 2.x
  (opaque first frame; no hold that can stick on black).
- **Trade-off:** Android 12+ still shows the OS splash (icon) until first draw — that
  is system chrome, not an app handshake. Android has no process-first Launch fade.
- **Amendment (2026-09-11, #424):** API 23–30 needed a `Theme.SplashScreen` starting
  theme while `installSplashScreen` + `OnExitAnimationListener` inflated
  `splash_screen_view` (`?attr/splashScreenIconSize`). `Theme.MyApp` alone crashed that
  inflation on Android 11. That theme existed only for the compat splash path.
- **Amendment (2026-09-13, #431):** The Android handshake is removed. Do not call
  `installSplashScreen`, do not keep the splash, do not set `OnExitAnimationListener`,
  do not host-hold Launch at alpha 0. First Android Compose frame is **opaque Launch**
  (2.x). The OS may still show a system splash until first draw; that is not app code.
  Olive `#262611` stays the starting-window / `windowSplashScreenBackground` fill.
  `Theme.MyApp.Splash` and `androidx.core:core-splashscreen` are gone. iOS / Desktop
  keep the process-first 240 ms fade. Do not recreate fade-from-alpha-0 on Android
  (splash would dismiss on the first transparent frame). `Theme.SplashScreen` is no
  longer required after dropping compat splash (#424 does not apply).
- **Revert path (historical):** the 2026-08-26 handshake (hold + keep condition + exit
  listener). Do not restore it. iOS plist can revert to an empty `UILaunchScreen` dict
  (that regresses to `systemBackground` — do not do this casually).

## Amendment (2026-11-29, UI refresh) — accepted by the owner 2026-12-06, in force

Decisions 1–4 and the amendments above remain in force until the owner signs the items below. Under ADR-0042-D3 Launch stops being dark-only: it follows the system setting and paints the design system’s `stage` token (EasyWatermark design system, version 21, guide 01), which has a light and a dark value. The system launch fill exists so the first app frame matches it, so it needs both values too. All three items depend on 0042-D3; none changes the timing rules.

- **0032-A1 — Android starting window takes both `stage` values (R16).**
  _From:_ Decision 1, “Starting-window / `windowSplashScreenBackground` stay olive `#262611`”.
  _To:_ `splash_screen_background` gets a light value and a `night` value, each equal to `stage` in that mode; it still backs `windowBackground` (API 23–30) and `windowSplashScreenBackground` (API 31+). The first Compose frame stays opaque Launch with no splash handshake.
  _Open point:_ on API 23–30 the starting window inherits status-bar icon colour from `Theme.BaseTheme`, whose parent is `Theme.Material3.Dark.NoActionBar`; over the light fill the icons need a light-mode variant (`windowLightStatusBar`, already set that way in `values-v31`). Android 9 and older usually report light, so they get the light fill.
- **0032-A2 — iOS launch colour takes both `stage` values (R16).**
  _From:_ Decision 2, “iOS: launch screen fill is `#262611` (`LaunchBackground` / `DesignEditorBg`)”.
  _To:_ the `LaunchBackground` colour set carries an Any (light `stage`) and a Dark (dark `stage`) appearance. Still no icon; the process-first fade stays. Also depends on 0042-D4: while `iOSApp.swift` pins `.preferredColorScheme(.dark)`, Compose Launch stays dark behind a light launch screen.
  _Open point:_ iOS caches launch screens per install, so the change has to be witnessed on a fresh install and after switching the system appearance; an upgraded device may show the old olive snapshot once.
- **0032-A3 — Desktop window fill follows Launch (R16, extension).** The row names only Android and iOS; this item covers the same gap on Desktop and can be signed or rejected on its own.
  _From:_ Decision 3 leaves Desktop on a process-first fade, and the window, root and macOS title band are painted with `DesignEditorBg` before and under the first frame (`DesktopWindowChrome.kt`, `EditorChromeColor.brand`).
  _To:_ the window background and title band take Launch’s `stage` for the current system mode until the editor opens, then the editor’s dark values. The process-first fade is unchanged. Depends on 0042-D4, including its open point on switching macOS appearance at runtime.
- **0032-A4 — The launch fill is the dark `stage` in both system modes (owner, 2026-12-06; see 0042-A1).** Every screen is dark again, so A1 to A3 keep only their dark value: Android `splash_screen_background` and its status-bar icons, the iOS `LaunchBackground` colour set (one entry) and `productBackground`, and the Desktop window fill no longer read the system setting. The fill is `stage` dark (`#151515`), not the old olive.

**What does not change.** Android: opaque first Launch frame, no `installSplashScreen`, keep condition, exit listener or host hold. iOS and Desktop: process-first fade, no icon on the iOS launch screen. Decision 4’s point that the launch fill is not taken from a Material colour holds; the Material `md_theme_*` Kotlin constants are retired by 0042-D2, but the XML `md_theme_dark_background` also backs the adaptive launcher icon (`mipmap-anydpi-v26/ic_launcher.xml`), which is logo, not UI, and must survive.

**Consequences.**
- Code: `app/src/main/res/values*/colors.xml` (a `values-night` colour), `iosApp/iosApp/Assets.xcassets/LaunchBackground.colorset`, `DesktopWindowChrome.kt`.
- Tests: `SplashScreenThemeTest` asserts that both window attributes resolve to `R.color.splash_screen_background`; that stays true, but its olive wording changes and a value check against the vendored tokens (0042-D8) is added for both modes.
- Today, with follow wallpaper on, Launch paints `MaterialTheme.colorScheme.background` from the wallpaper scheme over the olive starting window. Under 0027-A2 wallpaper colour never touches `stage`, so the starting window and the first frame match in both modes.
- On signing, the lead updates the `docs/CONTEXT.md` invariant “iOS launch fill is `#262611`” and the README index title of this ADR.
