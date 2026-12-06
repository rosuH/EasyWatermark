# ADR-0027: Wallpaper dynamic color + Content editor theme

**Status:** Accepted (2026-08-11); **amended 2026-12-06** (UI refresh amendment of 2026-11-29, accepted by the owner)  
**Owner decision:** grill-with-docs on cross-platform dynamic color (archived research [`2026-08-10-cross-platform-dynamic-color.md`](https://github.com/rosuH/EasyWatermark/blob/dae43630/docs/superpowers/research/2026-08-10-cross-platform-dynamic-color.md))  
**Supersedes in part:** ADR-0014 palette “keep/drop” product path for photo-driven chrome (S4d-41 drop remains for dormant Palette plumbing; **feature reopened** here under a different design)  
**Related:** ADR-0007 (`DynamicColorCapability` = wallpaper gate only), ADR-0011 (forced-dark parity)

## Context

Production Android (v2.10.0) had two independent color systems that were often conflated as “动态颜色”:

1. **Wallpaper Material You** — system wallpaper seed → whole-app M3 tokens (`:cmonet` / `DynamicColors` / Compose `dynamic*ColorScheme`), gated by OEM allowlist + About force flag.
2. **Photo Palette chrome** — `androidx.palette` from the preview bitmap → editor background / some panels (not a full scheme). Dormant in Compose, then **removed** (S4d-41 / ADR-0014 addendum).

CMP hosts showed an About “Force Dynamic Color” control that was a **no-op** on iOS/Desktop. iOS has no public wallpaper or system-accent seed API for third-party apps; Desktop accent is possible on Mac/Win but was **rejected** for this product. A multiplatform “Material You everywhere” story is false.

Owner wants both a real cross-platform dynamic feel (**from the open photo**) and honest Android wallpaper MY, without thin background-only tint.

## Decision

### 1. Two named systems (do not merge)

| Term | Meaning |
| --- | --- |
| **Wallpaper dynamic color** | Android-only whole-app scheme from **system wallpaper**. |
| **Content editor theme** | Full Editor-session M3 `ColorScheme` from the **currently selected photo**. |

`DynamicColorCapability` remains the **wallpaper** gate only. Content theme is a separate preference / application path.

_Avoid:_ one “dynamic color” flag meaning both; calling iOS/Desktop “Material You.”

### 2. Wallpaper dynamic color (Android)

- Keep shipping wallpaper MY via system APIs (`DynamicColors` / `dynamicDarkColorScheme` path; `:cmonet` may remain as indirection until absorption).
- **Remove OEM manufacturer allowlist** — availability follows `DynamicColors.isDynamicColorAvailable()` (and API level), not a hand-maintained brand list.
- Replace “force past OEM” semantics with an explicit **follow wallpaper** user preference (on → use system dynamic scheme when available; off → static brand scheme).
- **iOS / Desktop:** no wallpaper dynamic color; no system-accent theming in this product.

### 3. Content editor theme (all platforms)

- **Scope:** entire **Editor** surface (preview + inspector / supporting pane), a **full** dark M3 `ColorScheme` — not a single background wash.
- **Seed:** currently selected session image (filmstrip focus). Change selection → recompute (debounce + short transition). Hosts must apply brand→photo via a **single** `MaterialTheme` call site (no if/else remount of the Editor tree) so first-image seed does not flash as a full UI refresh.
- **Default:** **on**.
- **Priority:** while Editor is shown and follow-photo is on, **content theme outranks** wallpaper dynamic color on Android for that surface.
- **Brand:** **pure seed** — no harmonize toward brand amber `#FFB800` inside Editor. Amber returns when content theme is off or user leaves Editor.
- **Light/dark:** content scheme is always the **dark** recipe (forced-dark parity). Seed affects hue/chroma roles, not a sudden light Editor.
- **Fallback:** no image / decode or seed failure → static brand scheme (no sticky last-seed cache required).
- **Leave Editor** (Launch, About, …) → static brand; Android may again show wallpaper MY if follow-wallpaper is on.
- **Libraries:** generate scheme with **MaterialKolor** (MCU KMP). Do **not** reintroduce `androidx.palette` as the product path. Do **not** replace Android wallpaper consumption with MaterialKolor.

### 4. Preferences / About UX

| Preference | Android | iOS / Desktop | Default |
| --- | --- | --- | --- |
| Follow wallpaper | Yes | Hidden | Align with “use MY when system available” product default (implementation may map legacy `dynamic_color_force` carefully) |
| Follow current photo | Yes | Yes | **On** |

Copy must not claim Material You / wallpaper on non-Android.

### 5. Implementation stance (this ADR does not ship code)

- Docs + product policy only until a named implementation slice.
- J4: one dependency slice when adding MaterialKolor.
- Persist preferences in the existing prefs style (platform DataStore / current About storage) without inventing a second shadow store without cause.
- Visual gates: Android wallpaper path must not regress; Editor photo theme is a **new** baseline (screenshots), not a silent v2.10.0 pixel match for Editor chrome.

## Considered options (rejected)

| Option | Why not |
| --- | --- |
| Thin Palette bg only (historical B) | Owner: not enough; want full Editor theme |
| iOS/Desktop system accent | iOS: no public accent/wallpaper seed; Desktop accent optional cost rejected — photo only |
| OS wallpaper quantize on Desktop | Fragile, multi-monitor, privacy surface |
| Content theme = whole app including About | Over-tint; leave non-Editor on brand/wallpaper |
| Harmonize seed toward brand amber in Editor | Owner chose pure content immersion |
| Keep OEM allowlist | Owner: follow system availability only |
| Fold content into `DynamicColorCapability` | Overloads wallpaper gate; confuses platforms |
| Silent restore of `androidx.palette` | S4d-41 was correct for dead wiring; new design is MCU scheme |

## Consequences

- ADR-0014 S4d-41 “drop dormant Palette” stands for the old plumbing; **photo theming returns only as Content editor theme** per this ADR.
- Android wallpaper behavior **changes** vs v2.10.0 (no OEM list) — requires product/release note, not silent parity claim.
- iOS/Desktop About “force dynamic color” no-ops must be replaced by **follow photo** (and hide wallpaper controls).
- Glossary updated in `docs/CONTEXT.md` (`Wallpaper dynamic color`, `Content editor theme`, narrowed `DynamicColorCapability`).
- Implementation work is a follow-up milestone (capability split, MaterialKolor, Editor theme host, preference migration).

## Amendment (2026-11-29, UI refresh) — accepted by the owner 2026-12-06, in force

Decisions 1–5 above remain in force until the owner signs the items below. The amendment follows the EasyWatermark design system, version 21 (2026-11-29), guide 01 (colour): surfaces and text are neutral grey, `accent` marks only primary actions, selection and focus, photo colour never enters the UI, and wallpaper colour replaces only the accent group on Android. A tinted UI changes how the user judges the watermark’s colour on the photo, which is the judgement the editor exists for.

- **0027-A1 — Remove the Content editor theme (R01).**
  _From:_ Decision 3 (full photo-seeded dark `ColorScheme` over the editor, default on, outranking wallpaper colour, generated with MaterialKolor) and the “Follow current photo” row of Decision 4.
  _To:_ no UI colour is derived from the photo on any platform. The editor uses the fixed dark tokens (ADR-0042-D2, D3). `ContentEditorTheme`, `ContentEditorThemeHost`, `ContentEditorThemePreference`, the `followPhoto` preference with its About switch, and the MaterialKolor dependency are removed. Decision 1 then names one system, Wallpaper dynamic color.
  _Consequences:_
  - Code: `ui/theme/ContentEditorTheme.kt`; `EditorChromeColor` (`editorChromeColor()` → `surface`, `editorAccentColor()` → `accent-text`, `editorSelectedContainerColor()` → `selected`, per guide 12); host wiring in `AndroidEditorScreen`, `MainActivity`, `MainViewModel`, `IosProductRootHost`, `DesktopWindow` (including the `onChromeColorChange` callback that drives the Desktop window and title band); `UserPreferences.followPhoto` and `UserConfigRepository.KEY_FOLLOW_PHOTO`; `EwmMotionTokens.contentThemeTransitionMs`; `material-kolor` in `gradle/libs.versions.toml` and `shared/build.gradle.kts`.
  - Stored values (`…_key_follow_photo` in DataStore, `sp_follow_photo_ios` in `NSUserDefaults`, the Desktop preference) are no longer read. No user data is lost; clearing them is optional.
  - Strings: `about_follow_photo` leaves the default English in `composeResources/values` and `app/src/main/res/values`; translations are dropped through Weblate, not by hand.
  - Tests: `ContentEditorThemeTest` goes with the code; `EditorChromeColorTest` is rewritten against the tokens; `L1ProductUiTest.aboutFollowPhotoToggle` and the harness’s `followPhotoOn` are removed; `ProductThumbTest` pins `ProductThumb.UI_THUMB_MAX_EDGE` to `ContentEditorTheme.SEED_MAX_EDGE` and needs its own value.
  - ADR-0028’s `ThemeSeed` thumbnail purpose loses its only consumer. The ADR-0014 S4d-41 ruling (no `androidx.palette`) still stands; photo theming does not return in another form.
  - User-visible: the editor no longer changes colour with the selected photo.
- **0027-A2 — Wallpaper colour replaces only the accent group (R02).**
  _From:_ Decision 2, “Android-only whole-app scheme from system wallpaper”. Today `dynamicDarkColorScheme` replaces the whole Material scheme of the app (`:app` `ui/Theme.kt`, applied at the root of `MainActivity`), and reaches the editor only while follow-photo is off.
  _To:_ with follow wallpaper on and system dynamic colour available, only `accent`, `on-accent` and `accent-text` change, on every screen including the editor (the editor part depends on 0027-A1; if A1 is rejected, Decision 3’s priority stays and A2 applies outside the editor only): `accent` and `on-accent` take the system dynamic primary and onPrimary; `accent-text` takes the dark scheme’s primary on dark screens and the light scheme’s primary on light screens; a pair below 4.5:1 is adjusted in lightness until it passes; `accent-hover` and `accent-pressed` are derived from the new `accent`. Surfaces, text, lines, status colours and watermark presets never change (guide 01). The rest of Decision 2 stands: no OEM allowlist, the follow-wallpaper preference, `DynamicColorCapability` as the gate, nothing on iOS or Desktop.
  _Open point:_ the lightness adjustment needs one deterministic rule, pinned by a unit test. With MaterialKolor gone (0027-A1), it either picks a tone from the system’s own tonal palette (Android 12+ `system_accent1_*` colours) or uses a small local contrast function. Which pairs are checked (for example `accent-text` on `surface` and on `selected`, `on-accent` on `accent`) should be named in that test, since guide 01 says only “any pair”.
  _Consequences:_ the dynamic-colour branch of `:app` `AppTheme` no longer swaps the Material scheme; it overrides three tokens at the `:app` entry (guide 12). Launch and About keep neutral surfaces with wallpaper colour on, so the Launch first frame no longer paints a wallpaper-derived background over the starting window (see the ADR-0032 amendment). Android users with wallpaper colour on see only their wallpaper accent in the editor (today they get the whole wallpaper scheme there when follow-photo is off, and the photo theme when it is on).
- **0027-A3 — The wallpaper switch appears only where it works (R02, split).**
  _From:_ Decision 4, “Follow wallpaper: Android — Yes”; today the About switch is shown on every Android version (`showFollowWallpaperSwitch = true` in `MainActivity`), including versions without system dynamic colour.
  _To:_ the switch is shown only when the system offers dynamic colour (Android 12+ with dynamic colour available); it stays hidden on older Android, iOS and Desktop. The stored preference keeps its value.
  _Consequence:_ `DynamicColorCapability.isAvailable()` today means “system available and preference on”; the About screen needs a separate “system offers dynamic colour” query, which `:cmonet` already computes internally.

On signing, the lead retires the glossary term **Content editor theme**, narrows **Wallpaper dynamic color** to the accent group, and updates the `docs/CONTEXT.md` invariants and the AGENTS.md Theme rule (“Content editor theme is a separate path (ADR-0027)”).
