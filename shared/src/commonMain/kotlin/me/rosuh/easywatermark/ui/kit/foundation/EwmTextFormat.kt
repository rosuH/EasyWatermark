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
