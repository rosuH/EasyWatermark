package me.rosuh.easywatermark.ui.icons

import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.PathNode
import java.io.File

/**
 * Reads the design-system SVGs in `docs/design/icons/` independently of the Python generator,
 * so the tests can tell when the generated `EwmIcons` and the sources drift apart.
 * Handles the subset the icon set uses (absolute M / L / A / Z) and fails on anything else.
 */
internal object EwmIconSources {

    val dir: File by lazy {
        val relative = "docs/design/icons"
        val cwd = File(System.getProperty("user.dir")!!)
        listOf(File(cwd, relative), File(cwd.parentFile, relative))
            .firstOrNull { it.isDirectory }
            ?: error("$relative not found from user.dir=$cwd")
    }

    /** Glyph names (file stems without the `-20` / `-16` suffix), sorted. */
    fun glyphNames(): List<String> = svgFiles()
        .map { it.nameWithoutExtension.removeSuffix("-20").removeSuffix("-16") }
        .distinct()
        .sorted()

    fun svgFiles(): List<File> = dir.listFiles { file -> file.extension == "svg" }!!.sortedBy { it.name }

    fun file(name: String, master: EwmIconMaster): File =
        File(dir, if (master == EwmIconMaster.Size24) "$name.svg" else "$name-${master.px}.svg")

    data class Stroke(val width: Float, val cap: StrokeCap, val join: StrokeJoin, val miter: Float)

    data class Svg(val viewBox: String, val stroke: Stroke, val paths: List<List<PathNode>>)

    /** `ROOT_ATTRS` in generate.py, plus `xmlns` (which ElementTree reads as the namespace). */
    private val rootAttributes = setOf(
        "xmlns", "width", "height", "viewBox", "fill", "stroke", "stroke-width",
        "stroke-linecap", "stroke-linejoin", "stroke-miterlimit",
    )
    private val rootRegex =Regex("""<svg\b([^>]*)>""")
    private val attrRegex = Regex("""([A-Za-z:-]+)="([^"]*)"""")
    private val pathRegex = Regex("""<path\s+d="([^"]*)"\s*/>""")
    private val tokenRegex = Regex("""[A-Za-z]|[-+]?(?:\d+\.?\d*|\.\d+)(?:[eE][-+]?\d+)?""")

    fun read(file: File): Svg {
        val text = file.readText()
        val rootAttrs = rootRegex.find(text)?.groupValues?.get(1)
            ?: error("${file.name}: no <svg> element")
        val attrMatches = attrRegex.findAll(rootAttrs).toList()
        // Same strictness as generate.py: an attribute either reader does not convert would
        // change the artwork without changing the generated vector.
        check(attrRegex.replace(rootAttrs, "").isBlank()) { "${file.name}: unparsed <svg> attribute text" }
        val attrs = attrMatches.associate { it.groupValues[1] to it.groupValues[2] }
        check(attrs.size == attrMatches.size) { "${file.name}: duplicate <svg> attribute" }
        val unknown = attrs.keys - rootAttributes
        check(unknown.isEmpty()) { "${file.name}: unhandled <svg> attributes $unknown" }
        check(attrs["xmlns"] == "http://www.w3.org/2000/svg") { "${file.name}: xmlns must be the SVG namespace" }
        val px = attrs.getValue("viewBox").substringAfterLast(' ')
        for (dimension in listOf("width", "height")) {
            check(attrs[dimension] == null || attrs[dimension] == px) { "${file.name}: $dimension vs viewBox" }
        }
        check(attrs["fill"] == "none") { "${file.name}: fill must be none" }
        check(attrs["stroke"] == "currentColor") { "${file.name}: stroke must be currentColor" }
        val stroke = Stroke(
            width = attrs.getValue("stroke-width").toFloat(),
            cap = when (val cap = attrs["stroke-linecap"] ?: "butt") {
                "butt" -> StrokeCap.Butt
                "round" -> StrokeCap.Round
                "square" -> StrokeCap.Square
                else -> error("${file.name}: stroke-linecap $cap")
            },
            join = when (val join = attrs["stroke-linejoin"] ?: "miter") {
                "miter" -> StrokeJoin.Miter
                "round" -> StrokeJoin.Round
                "bevel" -> StrokeJoin.Bevel
                else -> error("${file.name}: stroke-linejoin $join")
            },
            miter = (attrs["stroke-miterlimit"] ?: "4").toFloat(),
        )
        val elementCount = Regex("""<(?!/|svg\b)[A-Za-z]""").findAll(text).count()
        val paths = pathRegex.findAll(text).map { parsePath(file.name, it.groupValues[1]) }.toList()
        check(elementCount == paths.size) { "${file.name}: elements other than <path d> are not handled" }
        val leftover = text
            .replace(Regex("""<\?xml[^>]*\?>"""), "")
            .replace(Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL), "")
            .replace(rootRegex, "")
            .replace("</svg>", "")
            .replace(pathRegex, "")
        check(leftover.isBlank()) { "${file.name}: unhandled content ${leftover.trim().take(40)}" }
        return Svg(attrs.getValue("viewBox"), stroke, paths)
    }

    private fun parsePath(fileName: String, d: String): List<PathNode> {
        val tokens = tokenRegex.findAll(d).map { it.value }.toList()
        val nodes = mutableListOf<PathNode>()
        var i = 0
        var command: Char? = null
        while (i < tokens.size) {
            val token = tokens[i]
            if (token[0].isLetter()) {
                command = token[0]
                i++
                if (command == 'Z') {
                    nodes += PathNode.Close
                    continue
                }
            }
            fun num(): Float = tokens.getOrNull(i++)?.toFloatOrNull()
                ?: error("$fileName: command $command is missing numbers")
            fun flag(): Boolean = when (tokens.getOrNull(i++)) {
                "0" -> false
                "1" -> true
                else -> error("$fileName: bad arc flag")
            }
            when (command) {
                'M' -> {
                    nodes += PathNode.MoveTo(num(), num())
                    command = 'L' // SVG: further pairs after M are implicit L.
                }
                'L' -> nodes += PathNode.LineTo(num(), num())
                // rx, ry, x-axis rotation, large-arc flag, sweep flag, end x, end y:
                // Compose's ArcTo takes them in the same order (large-arc = isMoreThanHalf,
                // sweep = isPositiveArc). Arguments evaluate left to right.
                'A' -> nodes += PathNode.ArcTo(num(), num(), num(), flag(), flag(), num(), num())
                else -> error("$fileName: path command $command is not handled")
            }
        }
        return nodes
    }
}
