package me.rosuh.easywatermark.render

/**
 * The same sweeps in a font that does not depend on the machine. When a place was chosen by the rounded
 * lines of each size, a growing text in this one hopped back and forth between two of its characters.
 */
class BundledFontLargeCellSweepTest : WatermarkLargeCellSweepTest() {
    override val fontFamily = bundledLatinCjkFontFamily(latinFirst = false)
}
