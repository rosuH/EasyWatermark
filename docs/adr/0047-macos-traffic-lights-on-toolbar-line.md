# ADR-0047: macOS traffic lights sit on the toolbar's centre line (FlatLaf native library)

**Status:** Accepted (owner 2026-12-03)
**Date:** 2026-12-02
**Owner decision:** “按 A 做” (lights on the toolbar's centre line, equal left and top margins) and “先用 FlatLaf 做本地原型”; the owner confirmed leaving full screen by hand
**Related:** ADR-0026 (large-window presentation), ADR-0031 / ADR-0034 (Desktop packaging and release), ADR-0042 (design system baseline), ADR-0046 (Desktop toolbar and menus)

## Context

On macOS the Desktop window uses full-window content with a transparent title bar, and the editor toolbar (48 dp) shares the title band with the traffic lights. AppKit leaves the lights at their default place (about 8.5 pt in and down, centres at 15.5 pt), 10 pt above the toolbar's centre line and with smaller margins than the toolbar's own content.

The runtime we ship is a stock JDK 17 (Zulu in `release.yml`), which has no AWT property for the title bar's height or the buttons' position. Routes tried or weighed:

- Skiko `disableTitleBar`: aborts at startup on macOS 27.3 (native crash in its custom-header setup).
- JetBrains Runtime custom title bar: works, but changes the runtime of every Desktop release.
- JNA or `jdk.incubator.foreign` with hand-written AppKit calls: a new dependency or runtime-image change plus native code we would own.
- Nucleus `decorated-window-jni`: its AWT backends are removed upstream from 2.6.
- A compact 28 pt toolbar that meets the lights where they are: no dependency, but macOS would need its own small button sizes.

## Decision

- **0047-D1 — FlatLaf's native macOS library places the lights.** `:desktopApp` depends on `com.formdev:flatlaf` 3.6.1 (Apache 2.0) and calls `FlatNativeMacLibrary.setWindowButtonsSpacing(window, Large)` and `getWindowButtonsBounds(window)`. FlatLaf is never installed as the Look and Feel. All references live in `DesktopMacWindowButtons.kt`; off macOS no FlatLaf class loads.
- **0047-D2 — Geometry.** “Large” gives the window an empty unified `NSToolbar`: lights 18.5 pt from the left and the top, centres at 25.5 pt (measured on macOS 27.3). The title band stays 52 dp; the 48 dp bar is lowered 2 dp (`toolbarTop`) so its centre meets the lights'. `toolbarStart` is the reported lights' area less the bar's own `space-8` and one more `space-8` (82 dp on macOS 27.3, where the area is 98 wide: the last light's 16 pt frame ends at 80, plus an 18 pt margin), replacing the hard-coded 76. The bar's first control box therefore starts one `space-8` inside the reported area, 10 pt clear of the last light's frame (its focus ring, drawn 4 pt outside the box, 6 pt clear), and the Back glyph about 20.5 pt after the last light's disc. The same inset applies to the editor toolbar, the inspector toolbar and the About / licences bar. There is no run-time switch: the spacing is always `Large`, with the fallback below.
- **0047-D3 — Same position for the window's life.** The spacing is applied once the window has its peer and re-asserted on every chrome re-apply; the lights do not move between Launch, editor, About and gallery.
- **0047-D4 — Fallback.** Another OS, a missing or refused library, or any error keeps the lights at AppKit's default and the band at 52 / 76 / 0, without a crash.
- **0047-D5 — Release pipeline unchanged.** No JVM arguments, runtime-image modules or packaging config change; the distributable grows by about 0.9 MB. Rollback HEAD: `084b23bc`.
- **0047-D6 — Desktop window minimum width 360 dp (owner 2026-12-03: “加，宽 360”).** On macOS, Windows and Linux the window's content cannot be narrower than 360 dp; a requested start width below it opens at 360. Reason: after the title-band inset the editor toolbar clips below about 214 dp and the typing bar's Cancel and Done overlap below 224 dp. The owner decided the width only; height is left effectively unconstrained (52 dp, the title band), since no product minimum height exists.

## Consequences

- AppKit now treats 66 pt as title bar: empty space between 52 and 66 pt also drags the window. Controls there still take clicks (checked on the inspector's first row).
- In full screen the lights hide and the toolbar keeps its start inset.
- The placement follows whatever AppKit does for a unified toolbar on each macOS version; the numbers above are from 27.3 and are read back at run time, not assumed.

## Evidence

Real window on macOS 27.3, packaged `createDistributable` app: clicks on Back, Add images and Export; a click at 56 pt on the inspector; dragging by the band; entering full screen. Leaving full screen confirmed by the owner. Tests as reported by the implementation worker: `:shared:desktopTest` 1251, `:shared:iosSimulatorArm64Test` 1121, `:app:testDebugUnitTest` 158, `:desktopApp:test` 12, all passing.

Second pass (2026-12-03, same machine, build at the 82 dp inset): Back's box at x 90 and the lights' frames at 18 / 41 / 64 (16 wide) in the phone shell at 620 × 800, the inspector at 1280 × 800, About and Open source licenses; the Back glyph about 20.5 pt after the last disc; About and licences seen in the light theme. `:desktopApp:test` 11 passing as reported by the implementation worker (the switch test removed).

## Open points

- A Developer ID signed and notarized build relies on Compose re-signing the dylib inside the FlatLaf jar, as it does for Skiko. Not tested.
- FlatLaf is recorded in `THIRD_PARTY_NOTICES.md` only (owner 2026-12-02); the in-app licence list, shared with Android and iOS which do not ship it, does not list it.
- Not checked: switching light/dark while the app runs, Windows and Linux real windows.
- Double-clicking the band does not zoom the window, with a synthetic double-click; the build at the rollback HEAD behaves the same, so this is not from this change. Not tried by hand.
- Releases are unsigned today (ADR-0031), so the signing point above matters only if that changes.
- The prototype switches (`-Dewm.desktop.macButtonsSpacing`, `-Dewm.desktop.macButtonsLog`) and the `Medium` spacing are removed (fix-9g); going back to AppKit's default placement means a code change or the rollback HEAD above.
- The native bounds read still runs on the AWT event thread, not AppKit's main thread: FlatLaf 3.6.1 reads the window's views from the calling thread. fix-9h keeps it rare (after an apply only, not on resize or show once settled, never in full screen); upstream fixes the threading in the unreleased 3.8.1. Upgrade when it is released.
