# ADR-0050: The watermark config is live in memory and stored behind the edit

**Status:** Proposed
**Date:** 2026-12-26
**Owner direction:** “把核心链路的性能提高100x” (make the core path 100x faster)
**Related:** ADR-0017 (shared Session), ADR-0033 (live overlay preview), ADR-0006 (DataStore)

## Context

Every slider tick was one `DataStore.edit`. DataStore writes a temporary file, calls `fsync` and renames it before it emits the new value, and the editor preview only ever read the emitted value. So the preview waited for the disk on every tick, and a drag queued one write per tick on Android, where the conflator in front of the store conflated nothing.

## Decision

- **0050-D1 — `WaterMarkRepository` owns the live config.** `waterMark` and `currentConfig()` return an in-memory value that starts from the store. Preview, export and Save As all read this value. DataStore keeps its keys, defaults, migrations and per-platform factories.
- **0050-D2 — Two kinds of edit.** *Live* edits (colour, opacity, size, angle, gaps, styles, tile mode, pattern offset, mark mode, bounds) change the live value before the call returns and are stored right behind it: one write in flight, then the newest state. *Stored* edits (text, icon, font) are on disk before the live value changes, and throw when the store refuses them, because hosts delete files after them and a reference must never be ahead of the store.
- **0050-D3 — Session publishes in the same frame.** `applyConfig` on the main thread is visible in `launchScreenUiStateFlow` when it returns, unless an earlier stored edit is still being written. Edits apply in call order.
- **0050-D4 — Hosts flush.** Each host calls `flushConfig()` when it goes to the background or closes. A trailing write that fails keeps its value in memory; the next edit or flush writes it again.

## Consequences

- A slider tick costs no disk write and no store round trip before the preview can change.
- A process killed right after an edit, before the trailing write and before the host's flush, loses that last edit. Before, the preview only showed values that were already stored. This is the price of the change.
- A live edit on a broken store no longer fails at the call; only `flushConfig()` reports it.
- Undo/redo and several watermarks (planned) need an in-memory owner of the config anyway; this is that owner, not a second one.

## Considered and rejected

- **A preview-only draft config in each host.** Three copies of the same clamping and ordering rules, and export would still have to wait for the store or read a different value.
- **Debouncing the store write but keeping the preview on the store.** It bounds the writes and makes the preview slower.
