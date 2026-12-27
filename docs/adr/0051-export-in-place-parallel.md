# ADR-0051: Export composes in place, runs photos in parallel within memory, and writes PNG with a shared encoder

**Status:** Proposed
**Date:** 2026-12-26
**Owner direction:** “把核心链路的性能提高100x” (make the core path 100x faster)
**Related:** ADR-0009 (EXIF strip), ADR-0010 (goldens), ADR-0018 (common raster), ADR-0033 (export still bakes)

## Context

A single export decoded the photo, copied it into a second full frame to draw the watermark, often into a third to flatten it on white, and then encoded. Batches ran one photo after another. The platform PNG encoders are single-threaded and took most of the time of a PNG export.

## Decision

- **0051-D1 — Compose into the decoded photo.** Exports decode into one private, mutable sRGB bitmap and call `CommonWatermarkPipeline.composeInto`. The result has the pixels of `compose`, which stays as the fallback for a bitmap that cannot be drawn into. A white flatten happens only when the source has transparency, in the same bitmap.
- **0051-D2 — Cells are memoised in the pipeline.** Equal inputs return the same frozen cell to preview and export. Opacity, tile mode and offsets apply when drawing and are not part of the key. Nobody may draw into, recycle or close a returned cell.
- **0051-D3 — Several photos at once, bounded by memory.** `ExportPipelinePort.maxParallelExports` decides per run from core count, free memory and the size of the photos; the default is one. Photos start in batch order. Progress, cancel, retry and per-photo results keep their rules, and output names are reserved in batch order so that two photos never share one; a failed photo leaves its number free on Desktop, and a retry fills it. Never more than half of the cores, and:

  | Host | At most | Memory counted per photo | Memory allowed |
  |---|---|---|---|
  | Android (API 26+; below it is always 1) | 4 | 8 bytes per pixel + 32 MiB | half of what is free above the low-memory threshold, up to 512 MiB; none on a low-RAM device |
  | iOS | 4 | 12 bytes per pixel + 32 MiB | half of what the process may still use |
  | Desktop | 6 | 10 bytes per pixel + 32 MiB | the JVM heap limit (a quarter of RAM by default), as a stand-in for physical memory |

  A photo of unknown size counts as a large one (48 to 50 MP).
- **0051-D4 — One PNG encoder for all platforms.** `render/png/PngEncoder` filters and deflates bands of rows on several cores. It is lossless, writes only `IHDR`, `sRGB`, `IDAT` and `IEND`, and gives the same bytes on every run on one device. Opaque images are written as RGB.
- **0051-D5 — Desktop codecs are Skia first.** Skia decodes (JPEG at a reduced size for the preview) and encodes JPEG; ImageIO stays as the fallback for what Skia cannot read. Quality values keep their meaning: the quantization tables are the same.

## Consequences

- Peak memory per photo falls by one to three full frames, which is what makes D3 possible.
- With several photos at once, files can finish out of batch order.
- PNG bytes differ from the platform encoders'; the pixels do not. Tests compare pixels.
- Desktop colours change for grayscale JPEG and PNG, CMYK JPEG without a profile, Display P3 PNG and PNG with `gAMA`: ImageIO got them wrong, and they now match the stored colours. Desktop JPEG files are about 8% smaller at the same quality.
- iOS saves photos to Photos while the rest of the batch still renders, one at a time and in batch order; a finished photo waits for the ones before it. A cancelled batch keeps the photos that were already saved, and the add-only prompt appears when the first photo is ready instead of after the batch.
- An Android JPEG export stays plain SDR. On Android 14, drawing into the decoded photo would keep its Ultra HDR gain map, which brightens the watermark, so the gain map is removed; from Android 15 on the system does that itself.
- On Skia, full frames are closed by hand after each photo, because the garbage collector does not see native memory. So are the cell and the scaled sticker that an export makes for one photo and does not memoise (stickers over 1 MiB decoded). A memoised cell is never freed by an export. The full-size sticker of a run is freed when the run ends and its last photo has drawn it. Two traps in Skiko 0.150.1: an open `Canvas` keeps the pixels of a closed bitmap until it is collected, and reading `Bitmap.pixelRef` leaks them for good.
- Known and unchanged: iOS exports a Display P3 JPEG or PNG with its P3 numbers under an sRGB label, so saturated colours come out weaker than in the preview. Fixing it changes exported colours and is the owner's decision.
- A parallel PNG batch on Desktop uses more memory than the old serial export (about 1.6 to 2.5 GiB resident against 1.1 GiB for 30 photos of 12 MP, six at once, on a 48 GiB machine). It is Java heap, mostly the finished file held twice before it is written; streaming it to the file would remove that.
- The memory limits are reasoned, not tuned on phones. A batch of 48 MP photos still needs a run on a physical iPhone and Android phone.
- The export raster rules of ADR-0018 stand. The faster tiling is used only where it gives the same pixels as one draw per cell.

## Considered and rejected

- **A GPU compose for export.** Not measured. The pixels would no longer match the goldens, a full-size photo can exceed the texture limit, and the result still has to be read back for the encoder.
- **Parallel decode and encode stages for one photo.** One JPEG decode and one JPEG encode are the floor of a single export; the platform codecs do both on one core.
