# Design tokens

- `tokens.json` is the token table of the EasyWatermark design system (colour in a dark and a light set, type, spacing, radius, shadow, size, breakpoint, duration, easing, opacity), copied unchanged from the design system artifact (ADR-0042-D8).
- Version: design system v21, vendored 2026-11-29.
- `EwmDesignTokensTest` (`shared/src/desktopTest`) asserts that every token here equals its Kotlin value in `ui/theme/` (both colour sets) and that Kotlin has no token this file lacks.
- To move to a later version, replace `tokens.json` with that version's table under a signed ADR amendment (ADR-0042-D1), update this README, and make the Kotlin tokens pass the test again.
