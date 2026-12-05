package me.rosuh.easywatermark.ui.icons

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * The three masters of the icon set. Each is drawn separately on its own canvas (guide 06),
 * so these sizes belong to the glyph files, not to the layout tokens that ask for them.
 */
enum class EwmIconMaster(val px: Int) {
    Size24(24),
    Size20(20),
    Size16(16),
    ;

    /** The size the master is drawn at; a master is never scaled to another size. */
    val size: Dp get() = px.dp

    companion object {
        /** Guide 06: ≤ 16 uses the 16 master, ≤ 20 the 20 master, anything larger the 24. */
        fun forSize(size: Dp): EwmIconMaster = when {
            size <= Size16.size -> Size16
            size <= Size20.size -> Size20
            else -> Size24
        }
    }
}

/**
 * One glyph of [EwmIcons] with its three masters. A master's [ImageVector] is built on first
 * use and cached for the life of the process.
 */
@Immutable
class EwmGlyph internal constructor(
    /** The design system's kebab-case name, e.g. `add-photos`; the SVG file stem. */
    val name: String,
    /** Reading-direction glyphs (guide 06) flip in right-to-left layouts. */
    val autoMirror: Boolean,
    private val build: (EwmIconMaster) -> ImageVector,
) {
    private val master24 by lazy { build(EwmIconMaster.Size24) }
    private val master20 by lazy { build(EwmIconMaster.Size20) }
    private val master16 by lazy { build(EwmIconMaster.Size16) }

    operator fun get(master: EwmIconMaster): ImageVector = when (master) {
        EwmIconMaster.Size24 -> master24
        EwmIconMaster.Size20 -> master20
        EwmIconMaster.Size16 -> master16
    }

    /** The master [EwmIconMaster.forSize] picks for [size]. */
    fun forSize(size: Dp): ImageVector = get(EwmIconMaster.forSize(size))

    override fun toString(): String = "EwmGlyph($name)"
}
