# ADR-0050: Share without saving renders into app-private storage, beside Export (Android, iOS)

**Status:** Accepted (owner 2026-12-27)
**Date:** 2026-12-07
**Issue:** rosuH/EasyWatermark#280 (also the open part of #193)
**Related:** export strips all EXIF, Android exports through the common raster, and session and export are path-first (their ADRs were removed in the 2026-12 docs cleanup); ADR-0042 / ADR-0043 / ADR-0046 (export surface and button vocabulary)

## Context

The reporter's flow is gallery → share to EasyWatermark → small adjustments → share straight to a messenger, with no watermarked duplicate left in the gallery. Share-in already works (`MainActivity.handleShareIntent`, `ACTION_SEND` / `ACTION_SEND_MULTIPLE`). Share-out exists only after an export: the export writes every photo to MediaStore `Pictures/<folder>/` and the result's Share sends those gallery URIs. So the part still missing is sharing the result without it landing in the gallery.

Constraints: the receiving app reads a shared URI whenever it likes (a messenger may upload in the background after the share sheet closed); the export must keep stripping EXIF; a batch share depends on the receiver taking `ACTION_SEND_MULTIPLE`; the export screen already has its moments (ready, running, done, partial, all failed, cancelled) with Cancel and Retry failed, and the owner does not want new panels, boxes or labels.

## Options

- **(a) A Share action beside Export that renders into app-private cache.** Same `AndroidExportPipelinePort` render and encode, written to `cacheDir/share/` and handed out by the existing FileProvider. Chosen.
- **(b) An export destination setting ("don't keep a copy").** Same rendering as (a), but as a persistent mode of the Destination line. Rejected: a remembered mode that makes Export stop saving is a trap the next time (exports "vanish"), the Destination line would turn from a hint into a control (a new interaction), and the user still needs two taps (Export, then Share) for the one thing they came to do.
- **(c) Export to the gallery, share, then delete the MediaStore row.** Rejected: there is no signal for when the receiver has finished reading, so deleting breaks slow or background readers; gallery and backup apps (Google Photos) can pick the row up before it is gone, so the gallery is not reliably clean; below API 29 it still needs storage permission; a failed delete leaves exactly the duplicate the user wanted to avoid.

## Decision

- **0050-D1 — One action, beside Export.** On Android the export's commit slot before the export holds Export (primary) and Share (secondary, `EwmIcons.ShareAndroid`, the existing `share` string) side by side through the commit slot's existing pair layout (stacked when the labels do not fit). Share runs the batch as a share run. No setting, no new panel.
- **0050-D2 — Same export path, other target.** A share run is the Session's normal export loop (progress, per-photo rows, Cancel export, Retry failed, part results) with `ExportTarget.ShareCache`: `AndroidExportPipelinePort` renders through `CommonWatermarkPipeline` / `AndroidCommonRaster` and encodes with the same `Bitmap.compress`, so outputs carry no EXIF, then writes `cacheDir/share/ewm_<millis>[_n].<ext>` and returns its FileProvider URI (`share_exports` in `filepaths.xml`). Nothing is inserted into MediaStore or written under `Pictures/`; no storage permission is asked on any API level. A failed write deletes its file.
- **0050-D3 — Share sheet.** A share run that rendered every photo opens the system share sheet by itself, once, and only while the app is in front (otherwise on return). One photo goes as `ACTION_SEND`, several as `ACTION_SEND_MULTIPLE`, every URI also in the intent's `ClipData` so the read grant covers all of them. A cancelled, failed or part run does not open it: the export shows the result, and its Share sends what rendered.
- **0050-D4 — Result of a share run.** The Destination line reads "Destination: Share only, not saved" from the run on; a cancelled run's heading reads "Cancelled (n of m ready to share)". The result actions are Share and **Save to gallery** (an export of the same batch to the gallery) instead of View in gallery, since nothing is in the gallery. As with an export, a run that rendered nothing offers Retry alone, and a result whose photos, watermark, placement or settings changed since gives way to Export and Share. Retry failed of a share run stays a share run.
- **0050-D5 — Switching target re-renders.** The Session skips photos that already succeeded (so Retry failed does not redo them); when a run's target differs from the previous run's, the host first resets the batch's job states, so Save to gallery after a share run (and Share after a gallery export's reset) renders every photo for its own target.
- **0050-D6 — Cache lifetime.** Shared files are not deleted when the share returns, because the receiver may still be reading. Files older than one hour are pruned at process start and before each share run; the batch's current share outputs are kept so a retry or a second Share still works. The system may also clear the cache under storage pressure.
- **0050-D7 — Gallery export unchanged.** Export, its result's Share and View in gallery behave as before (the share intent now also fills `ClipData` and reports a missing receiver with the existing share-failed toast).

## Consequences

- The gallery stays clean for the share flow; the cost is up to an hour of rendered copies in app cache.
- `ACTION_SEND_MULTIPLE` support is the receiver's choice; apps that take one image get the first or refuse, as with the gallery export's Share today.
- Rendering for a share costs the same time as an export; the progress and Cancel the user already knows apply.

## Parity and follow-up

- **iOS (0050-D8):** same action, placement, strings, auto-open rule (full success only) and result as Android (D1, D3, D4), so one owner change covers both.
  - A share run is the Session's export loop with `ExportTarget.ShareCache` routed through `IosShareExportRouting`: `IosExportPipelinePort` renders through `IosFinalRenderSpine` as for an export (no EXIF) and writes `tmp/ewm_share/ewm_<uuid>.<ext>` instead of the gallery temp `ewm_out_*`. The host never calls `onSaveToPhotos` for it (`IosShareWithoutSaving` has no Photos edge); no Photos permission is asked.
  - Every rendered file of the batch goes to one `UIActivityViewController` (Swift `presentShare(paths:onComplete:)`). iOS reports when the sheet is done, unlike Android, so the share-only files it was given are deleted then — done, cancelled or failed alike — and at once if the sheet cannot show. Share again from the result renders the removed files anew, failed photos included, and then opens the sheet with what rendered even if some failed again (not after a cancel or when nothing rendered); the automatic open after a share run or a retry stays full success only. Share files of other batches go before each share run; a process killed with the sheet open leaves files that go at the next process start (`IosShareExportRouting.sweepLeftoversOnce` from the services singleton).
  - D5 holds: a run to another target resets the batch first, so Save to gallery renders and saves every photo; a share run also renders again a photo whose share file is gone. A gallery retry never renders again a photo whose temp file is gone, so Photos gets no duplicate.
  - The result's Share after a normal export now also hands over every exported file of the batch in one sheet (it handed over the last one only); those `ewm_out_*` temps are not deleted by the sheet, as before.
  - The completion handler is the receiver's signal on iOS: a share extension that kept the file URL to read after it closed would find it gone. Apple's extensions and the usual messengers copy the item before completing; a device run with the owner's apps confirms it.
- **Desktop:** no follow-up. There is no gallery to pollute (export goes to a chosen folder) and no system share target in the product.

## Owner decisions (2026-12-27)

The owner accepted these as built:

- Placement: Share sits before the export beside Export, Export staying primary.
- Wording: the button reuses "Share"; new strings "Destination: Share only, not saved", "Save to gallery", "Cancelled (%1$d of %2$d ready to share)". Other locales are left to Weblate.
- The share sheet opens automatically only after a full success.
- One hour as the prune age.
- Save to gallery shows only when the share run rendered at least one photo.

## Evidence

Unit tests: `ShareExportPolicyTest` (target switch reset, auto-open rule, file naming, pruning), `AndroidShareCacheExportTest` (Robolectric: FileProvider URI under `share_exports`, no MediaStore row on API 34, nothing under `Pictures/` on API 28, no APP1/EXIF segment in the JPEG, encode failure leaves no file, gallery target unchanged, one vs several share intents with `ClipData`), `EditorExportShareOnlyTest` (when the share-only result shows), `EditorExportUiTest.sheet_shareWithoutSaving` (buttons, destination line, cancelled heading, result actions). iOS: `IosShareExportTest` (share folder ownership, delete and sweep; the port writes a share run into the share folder, not `ewm_out_*`, with no EXIF from an EXIF source; a failed write leaves no file), `IosShareWithoutSavingTest` (coordinator: one sheet with every output in batch order, completion deletes share files only, full-success-only auto-open, target switch reset and re-render of removed outputs; host: a share run makes no Photos call, hands all three files to one sheet, completion removes them, sharing again re-renders; a part failure opens no sheet and leaves no file for the failed photo). Device run: pending.
