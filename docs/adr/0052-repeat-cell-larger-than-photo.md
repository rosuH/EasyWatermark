# ADR-0052: A repeated watermark always shows, also when one cell is larger than the photo

**Status:** Proposed
**Date:** 2026-12-26
**Owner direction:** “把大间距导出没水印的问题也修了” (also fix the export without a watermark at large gaps)
**Related:** ADR-0033 (live overlay), ADR-0040 (preview gestures, repeat origin), ADR-0051 (export in place)

## Context

In REPEAT mode the grid started at the photo's top-left corner, and a mark sits in the middle of its cell. Once a cell was more than about twice as large as the photo, the mark lay outside it. Preview and export then showed no watermark, and the export still reported success. Two lines of text at size 50 with both gaps at 248 were enough. Long slanted text could do the same without any gap.

## Decision

- **0052-D1 — Cells that fit do not change.** On an axis where the cell is no larger than the photo, the grid starts at the repeat offset times the photo, as before. Every such export keeps its pixels.
- **0052-D2 — A larger cell is centred.** On an axis where the cell is larger than the photo, offset 0 centres the mark on the photo. At offset 0 both rules give the same place where cell and photo are equally large, so a slider does not make the mark jump there. A mark that was dragged to the very edge can move once at that point, by up to a quarter of the photo, because D3 then pulls it inside.
- **0052-D3 — Something visible stays in the photo.** The mark's centre stays in the photo while it is dragged. That is not enough for slanted text in a corner or for a mark that is empty in the middle, so each cell also carries `MarkSpots`: up to 64 characters of a text, up to 64 visible pixels of a sticker. If none of them is well inside the photo, the cell moves until one is, even if that takes the centre outside. Which one is a matter of the way it needs, and of a weight that depends on its direction in the unrotated mark. Without the weight the equal sides of a ring or a frame changed places at every step of a slider.
- **0052-D4 — One function decides.** `repeatOrigin` gives the origin to the preview, gesture drafts, hit testing and the export. The comparison uses the pitch of one cell, never that of a stitched tile.
- **0052-D5 — Stored offsets.** For a larger cell the offset is reduced by whole photos. A drag stores the offset of the place that is shown, so the next drag starts at once.

## Consequences

- Some existing settings look different: a mark that was cut off at the right or bottom edge is now in the middle, and a line of text wider than the photo is cut on both sides instead of only at its end.
- The promise is that something shows, not that all of it can be read. In a corner about one character is certain. An offset set on a tall photo can leave a wide photo of the same batch with a few characters in its corner.
- Exceptions: a lone `.` on a photo lower than one line of text, because a character's box does not say where its ink is; and a sticker of nothing but lines 1 to 2 pixels thick, because scaling it down can drop the line that was chosen.
- A slider can still move a mark once by a large step: when a mark at the edge outgrows the photo, or when the last visible side of a ring or a frame leaves it and another takes over. Turning the angle can do this at several angles.
- Text measures slightly differently at preview and export size. Where two characters are almost equally near, each side can choose another one. In 60,000 random settings with a larger cell, 11 differed by more than a tenth of the photo's short side.
- A drag that takes hold of the next mark, half visible at the opposite edge, moves it by the difference between cell and photo first. D5 has no offset for that place.
- A sticker's cell is measured in the sticker's own pixels, so its size differs between preview and export. That is older than this decision and stays open. Both now show a mark.
- Single mode (CLAMP) does not change.
