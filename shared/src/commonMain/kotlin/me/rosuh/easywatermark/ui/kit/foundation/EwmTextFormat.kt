package me.rosuh.easywatermark.ui.kit.foundation

/**
 * A photo's pixel size as every page writes it, `1067 × 1600`: digits, the multiplication sign and
 * no-break spaces, so it never breaks across lines (TopBar's file block, ExportList rows, the
 * low-resolution Hint). Show it in `value` / `value-sm` with left-to-right text direction.
 */
fun ewmPixelSize(widthPx: Int, heightPx: Int): String = "$widthPx × $heightPx"

/**
 * User text shown on one line (a template chip, a font sample): its line breaks become spaces.
 * The full text stays the accessible name.
 */
fun ewmSingleLine(text: String): String = text.replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')

/**
 * A formatted sentence with its number pairs kept on one line: the spaces in `640 × 480` and `2 / 3`
 * become no-break ones (guide 02). For translated strings, whose files write ordinary spaces; a size
 * shown on its own is [ewmPixelSize].
 */
fun ewmKeepNumbersTogether(text: String): String =
    NumberPair.replace(text) { "${it.groupValues[1]}\u00A0${it.groupValues[2]}\u00A0" }

/** A digit, `×` or `/` between ordinary spaces, and a digit after it (left for the next match: `1 / 2 / 3`). */
private val NumberPair = Regex("([0-9]) ([×/]) (?=[0-9])")
