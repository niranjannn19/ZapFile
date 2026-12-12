package app.zapfile.core.pptx

import app.zapfile.core.ooxml.Zipped
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.ooxml.attr
import app.zapfile.core.ooxml.child
import app.zapfile.core.ooxml.childElements
import app.zapfile.core.ooxml.elements
import app.zapfile.core.ooxml.relationId
import org.w3c.dom.Element
import java.io.InputStream

/*
 * A simple PowerPoint (.pptx) reader for PowerPoint to PDF. It reads what most slides are made of:
 * text boxes (size, bold, italic, underline, colour, alignment, bullets), pictures, filled shapes,
 * simple tables and background colours or pictures, including what the layout and master add.
 * Charts, SmartArt, animations, gradients and effects are skipped. All sizes are in points.
 */

data class Box(val x: Float, val y: Float, val width: Float, val height: Float)

enum class Align { LEFT, CENTER, RIGHT, JUSTIFY }

enum class Anchor { TOP, MIDDLE, BOTTOM }

data class SlideRun(
    val text: String,
    val sizePt: Float,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    val color: Int = 0xFF000000.toInt(),
)

data class SlideParagraph(val runs: List<SlideRun>, val align: Align = Align.LEFT, val bullet: String? = null, val level: Int = 0) {
    val text: String get() = runs.joinToString("") { it.text }
}

sealed interface SlideItem { val box: Box }

data class SlideShape(
    override val box: Box,
    val fill: Int? = null,
    val line: Int? = null,
    val ellipse: Boolean = false,
    val paragraphs: List<SlideParagraph> = emptyList(),
    val anchor: Anchor = Anchor.TOP,
) : SlideItem

class SlidePicture(override val box: Box, val bytes: ByteArray) : SlideItem

data class SlideTable(override val box: Box, val rows: List<List<String>>, val sizePt: Float = 12f) : SlideItem

class Slide(val background: Int?, val backgroundPicture: ByteArray?, val items: List<SlideItem>)

class SlideDeck(val widthPt: Float, val heightPt: Float, val slides: List<Slide>)

object PptxReader {

    private const val EMU_PER_POINT = 12700f
    const val MAX_SLIDES = 500

    fun read(input: InputStream): SlideDeck {
        val parts = Zipped.unzip(input) { it.startsWith("ppt/") }
        val presentation = parts["ppt/presentation.xml"] ?: throw ZippedFileException("This is not a PowerPoint file")
        val root = Zipped.parse(presentation).documentElement
        val size = root.elements("sldSz").firstOrNull()
        val width = (size?.attr("cx")?.toFloatOrNull() ?: 9_144_000f) / EMU_PER_POINT
        val height = (size?.attr("cy")?.toFloatOrNull() ?: 6_858_000f) / EMU_PER_POINT
        val rels = Zipped.relations(parts["ppt/_rels/presentation.xml.rels"], "ppt/presentation.xml")
        val slideParts = root.elements("sldId").mapNotNull { rels[it.relationId()] }.filter { it in parts }.take(MAX_SLIDES)
        if (slideParts.isEmpty()) throw ZippedFileException("This presentation has no slides")
        val reader = Reader(parts)
        return SlideDeck(width, height, slideParts.map { reader.slide(it) })
    }

    private fun relsPath(part: String) = part.substringBeforeLast('/') + "/_rels/" + part.substringAfterLast('/') + ".rels"

    /** A shape's placeholder kind and number, used to find its position on the layout or master. */
    private data class Placeholder(val type: String, val index: String?)

    private class Layer(val part: String, val root: Element, val rels: Map<String, String>)

    private class Reader(val parts: Map<String, ByteArray>) {

        private val cache = HashMap<String, Layer?>()

        fun layer(part: String?): Layer? {
            part ?: return null
            return cache.getOrPut(part) {
                parts[part]?.let { Layer(part, Zipped.parse(it).documentElement, Zipped.relations(parts[relsPath(part)], part)) }
            }
        }

        private fun relatedOfType(layer: Layer, kind: String): String? {
            val xml = parts[relsPath(layer.part)] ?: return null
            val rel = Zipped.parse(xml).documentElement.elements("Relationship").firstOrNull { it.getAttribute("Type").endsWith("/$kind") } ?: return null
            return Zipped.resolve(layer.part, rel.getAttribute("Target"))
        }

        fun slide(part: String): Slide {
            val slide = layer(part)!!
            val layout = relatedOfType(slide, "slideLayout")?.let { layer(it) }
            val master = layout?.let { relatedOfType(it, "slideMaster") }?.let { layer(it) }
            val theme = master?.let { relatedOfType(it, "theme") }?.let { parts[it] }?.let { themeColors(it) } ?: emptyMap()
            val colors = Colors(theme)

            // Background: the slide's own, else the layout's, else the master's.
            var background: Int? = null
            var backgroundPicture: ByteArray? = null
            for (l in listOfNotNull(slide, layout, master)) {
                val bg = l.root.elements("bg").firstOrNull() ?: continue
                val bgPr = bg.child("bgPr")
                val solid = bgPr?.child("solidFill")
                val blip = bgPr?.child("blipFill")?.elements("blip")?.firstOrNull()
                when {
                    solid != null -> background = colors.of(solid)
                    blip != null -> backgroundPicture = blip.attr("embed")?.let { l.rels[it] }?.let { parts[it] }
                    bg.child("bgRef") != null -> background = colors.of(bg.child("bgRef")!!)
                }
                if (background != null || backgroundPicture != null) break
            }

            val items = ArrayList<SlideItem>()
            // Decorations from the master and layout come first (behind), unless the slide hides them.
            val showMaster = slide.root.attr("showMasterSp") != "0"
            if (showMaster) {
                if (layout?.root?.attr("showMasterSp") != "0") master?.let { readTree(it, colors, null, null, items, decorationsOnly = true) }
                layout?.let { readTree(it, colors, master, null, items, decorationsOnly = true) }
            }
            readTree(slide, colors, layout, master, items, decorationsOnly = false)
            return Slide(background, backgroundPicture, items)
        }

        private fun readTree(layer: Layer, colors: Colors, parent: Layer?, grand: Layer?, into: MutableList<SlideItem>, decorationsOnly: Boolean) {
            val tree = layer.root.elements("spTree").firstOrNull() ?: return
            readGroup(tree, layer, colors, parent, grand, into, Transform.IDENTITY, decorationsOnly)
        }

        private fun readGroup(
            group: Element, layer: Layer, colors: Colors, parent: Layer?, grand: Layer?,
            into: MutableList<SlideItem>, transform: Transform, decorationsOnly: Boolean,
        ) {
            for (element in group.childElements()) {
                when (element.localName) {
                    "sp" -> shape(element, layer, colors, parent, grand, transform, decorationsOnly)?.let { into += it }
                    "pic" -> if (!decorationsOnly || placeholderOf(element) == null) picture(element, layer, transform)?.let { into += it }
                    "graphicFrame" -> if (!decorationsOnly) table(element, colors, transform)?.let { into += it }
                    "grpSp" -> {
                        val xfrm = element.child("grpSpPr")?.child("xfrm")
                        readGroup(element, layer, colors, parent, grand, into, transform.then(xfrm), decorationsOnly)
                    }
                }
            }
        }

        private fun placeholderOf(element: Element): Placeholder? {
            val ph = element.elements("ph").firstOrNull() ?: return null
            return Placeholder(ph.attr("type") ?: "body", ph.attr("idx"))
        }

        /** The same placeholder on the layout or master, matched by number first, then by kind. */
        private fun inherited(ph: Placeholder, layer: Layer?): Element? {
            layer ?: return null
            val shapes = layer.root.elements("sp")
            ph.index?.let { idx -> shapes.firstOrNull { placeholderOf(it)?.index == idx }?.let { return it } }
            val wanted = when (ph.type) {
                "ctrTitle" -> listOf("ctrTitle", "title")
                "subTitle" -> listOf("subTitle", "body")
                else -> listOf(ph.type)
            }
            return shapes.firstOrNull { placeholderOf(it)?.type in wanted }
        }

        private fun shape(
            element: Element, layer: Layer, colors: Colors, parent: Layer?, grand: Layer?, transform: Transform, decorationsOnly: Boolean,
        ): SlideShape? {
            val ph = placeholderOf(element)
            if (decorationsOnly && ph != null) return null // placeholders on layouts are just empty frames
            val fromLayout = ph?.let { inherited(it, parent) }
            val fromMaster = ph?.let { inherited(it, grand) ?: fromLayout?.let { l -> placeholderOf(l)?.let { p -> inherited(p, grand) } } }
            val xfrm = element.child("spPr")?.child("xfrm") ?: fromLayout?.child("spPr")?.child("xfrm") ?: fromMaster?.child("spPr")?.child("xfrm")
            val box = transform.box(xfrm) ?: return null
            val spPr = element.child("spPr")
            val geometry = spPr?.child("prstGeom")?.attr("prst")
            val fill = spPr?.child("solidFill")?.let { colors.of(it) }
                ?: if (spPr?.child("noFill") == null) element.child("style")?.child("fillRef")?.takeIf { geometry != null && ph == null }?.let { colors.of(it) } else null
            val line = spPr?.child("ln")?.takeIf { it.child("noFill") == null }?.child("solidFill")?.let { colors.of(it) }
            val body = element.child("txBody")
            val kind = ph?.type
            val isTitle = kind == "title" || kind == "ctrTitle"
            val defaultSize = when (kind) {
                "ctrTitle" -> 44f
                "title" -> 36f
                "subTitle" -> 24f
                "body" -> 24f
                null -> 18f
                else -> 18f
            }
            val bulleted = ph != null && !isTitle && kind != "subTitle" && kind != "dt" && kind != "ftr" && kind != "sldNum"
            val paragraphs = body?.let { paragraphs(it, colors, defaultSize, bulleted, if (kind == "ctrTitle" || kind == "subTitle") Align.CENTER else Align.LEFT) }.orEmpty()
            val anchorAttr = body?.child("bodyPr")?.attr("anchor")
                ?: fromLayout?.child("txBody")?.child("bodyPr")?.attr("anchor")
                ?: fromMaster?.child("txBody")?.child("bodyPr")?.attr("anchor")
            val anchor = when (anchorAttr) {
                "ctr" -> Anchor.MIDDLE
                "b" -> Anchor.BOTTOM
                "t" -> Anchor.TOP
                else -> if (isTitle) Anchor.MIDDLE else Anchor.TOP
            }
            if (paragraphs.all { it.text.isBlank() } && fill == null && line == null) return null
            return SlideShape(box, fill, line, ellipse = geometry == "ellipse", paragraphs = paragraphs, anchor = anchor)
        }

        private fun paragraphs(body: Element, colors: Colors, defaultSize: Float, bulleted: Boolean, defaultAlign: Align): List<SlideParagraph> {
            var number = 0
            return body.childElements().filter { it.localName == "p" }.map { p ->
                val pPr = p.child("pPr")
                val level = pPr?.attr("lvl")?.toIntOrNull() ?: 0
                val align = when (pPr?.attr("algn")) {
                    "ctr" -> Align.CENTER
                    "r" -> Align.RIGHT
                    "just", "dist" -> Align.JUSTIFY
                    "l" -> Align.LEFT
                    else -> defaultAlign
                }
                val levelSize = (defaultSize - level * 2f).coerceAtLeast(10f)
                val paraSize = pPr?.child("defRPr")?.attr("sz")?.toFloatOrNull()?.div(100f)
                val runs = p.childElements().mapNotNull { r ->
                    when (r.localName) {
                        "r", "fld" -> {
                            val rPr = r.child("rPr")
                            SlideRun(
                                text = r.child("t")?.textContent ?: "",
                                sizePt = rPr?.attr("sz")?.toFloatOrNull()?.div(100f) ?: paraSize ?: levelSize,
                                bold = rPr?.attr("b").let { it == "1" || it == "true" },
                                italic = rPr?.attr("i").let { it == "1" || it == "true" },
                                underline = rPr?.attr("u").let { it != null && it != "none" },
                                color = rPr?.child("solidFill")?.let { colors.of(it) } ?: colors.text,
                            )
                        }
                        "br" -> SlideRun("\n", paraSize ?: levelSize, color = colors.text)
                        else -> null
                    }
                }
                val hasText = runs.any { it.text.isNotBlank() }
                val bullet = when {
                    !hasText -> null
                    pPr?.child("buNone") != null -> null
                    pPr?.child("buChar") != null -> pPr.child("buChar")?.attr("char") ?: "•"
                    pPr?.child("buAutoNum") != null -> "${++number}."
                    bulleted -> "•"
                    else -> null
                }
                SlideParagraph(runs, align, bullet, level)
            }
        }

        private fun picture(element: Element, layer: Layer, transform: Transform): SlidePicture? {
            val box = transform.box(element.child("spPr")?.child("xfrm")) ?: return null
            val embed = element.elements("blip").firstOrNull()?.attr("embed") ?: return null
            val bytes = layer.rels[embed]?.let { parts[it] } ?: return null
            return SlidePicture(box, bytes)
        }

        private fun table(element: Element, colors: Colors, transform: Transform): SlideTable? {
            val tbl = element.elements("tbl").firstOrNull() ?: return null
            val box = transform.box(element.child("xfrm")) ?: return null
            val rows = tbl.elements("tr").map { tr ->
                tr.childElements().filter { it.localName == "tc" }.map { tc ->
                    tc.elements("p").joinToString("\n") { p -> p.elements("t").joinToString("") { it.textContent } }
                }
            }
            val size = tbl.elements("rPr").firstNotNullOfOrNull { it.attr("sz")?.toFloatOrNull() }?.div(100f) ?: 14f
            return SlideTable(box, rows, size)
        }
    }

    /** Group shapes move and stretch their children; this follows those changes. */
    private class Transform(val dx: Float, val dy: Float, val sx: Float, val sy: Float) {
        fun box(xfrm: Element?): Box? {
            xfrm ?: return null
            val off = xfrm.child("off") ?: return null
            val ext = xfrm.child("ext") ?: return null
            val x = (off.attr("x")?.toFloatOrNull() ?: return null) / EMU_PER_POINT
            val y = (off.attr("y")?.toFloatOrNull() ?: return null) / EMU_PER_POINT
            val w = (ext.attr("cx")?.toFloatOrNull() ?: return null) / EMU_PER_POINT
            val h = (ext.attr("cy")?.toFloatOrNull() ?: return null) / EMU_PER_POINT
            return Box(dx + x * sx, dy + y * sy, w * sx, h * sy)
        }

        fun then(xfrm: Element?): Transform {
            xfrm ?: return this
            fun read(name: String, a: String) = xfrm.child(name)?.attr(a)?.toFloatOrNull()?.div(EMU_PER_POINT)
            val offX = read("off", "x") ?: 0f
            val offY = read("off", "y") ?: 0f
            val extX = read("ext", "cx") ?: 0f
            val extY = read("ext", "cy") ?: 0f
            val chOffX = read("chOff", "x") ?: offX
            val chOffY = read("chOff", "y") ?: offY
            val chExtX = read("chExt", "cx") ?: extX
            val chExtY = read("chExt", "cy") ?: extY
            val scaleX = if (chExtX > 0f) extX / chExtX else 1f
            val scaleY = if (chExtY > 0f) extY / chExtY else 1f
            // child point p -> group: off + (p - chOff) * scale, then this transform on top.
            return Transform(dx + (offX - chOffX * scaleX) * sx, dy + (offY - chOffY * scaleY) * sy, sx * scaleX, sy * scaleY)
        }

        companion object {
            val IDENTITY = Transform(0f, 0f, 1f, 1f)
        }
    }

    /** Theme colours (dk1, lt1, accent1...) as ARGB. */
    private fun themeColors(xml: ByteArray): Map<String, Int> {
        val scheme = Zipped.parse(xml).documentElement.elements("clrScheme").firstOrNull() ?: return emptyMap()
        return scheme.childElements().associate { slot ->
            val c = slot.childElements().firstOrNull()
            val hex = when (c?.localName) {
                "srgbClr" -> c.attr("val")
                "sysClr" -> c.attr("lastClr")
                else -> null
            }
            slot.localName to (hex?.let { parseHex(it) } ?: 0xFF000000.toInt())
        }
    }

    private fun parseHex(hex: String): Int? = hex.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }

    /** Turns colour XML into ARGB, using the theme for scheme colours; brightness changes are applied simply. */
    private class Colors(val theme: Map<String, Int>) {
        val text: Int get() = theme["dk1"] ?: 0xFF000000.toInt()

        fun of(container: Element): Int? {
            val c = container.childElements().firstOrNull { it.localName in setOf("srgbClr", "schemeClr", "sysClr", "prstClr") } ?: return null
            val base = when (c.localName) {
                "srgbClr" -> c.attr("val")?.let { parseHex(it) }
                "sysClr" -> c.attr("lastClr")?.let { parseHex(it) }
                "prstClr" -> when (c.attr("val")) { "white" -> 0xFFFFFFFF.toInt(); "black" -> 0xFF000000.toInt(); else -> null }
                else -> when (val name = c.attr("val")) {
                    "tx1" -> theme["dk1"]
                    "bg1" -> theme["lt1"]
                    "tx2" -> theme["dk2"]
                    "bg2" -> theme["lt2"]
                    else -> theme[name]
                }
            } ?: return null
            var r = (base shr 16) and 0xFF
            var g = (base shr 8) and 0xFF
            var b = base and 0xFF
            val lumMod = c.child("lumMod")?.attr("val")?.toFloatOrNull()?.div(100_000f)
            val lumOff = c.child("lumOff")?.attr("val")?.toFloatOrNull()?.div(100_000f)
            if (lumMod != null || lumOff != null) {
                val mod = lumMod ?: 1f
                val off = (lumOff ?: 0f) * 255f
                r = (r * mod + off).toInt().coerceIn(0, 255)
                g = (g * mod + off).toInt().coerceIn(0, 255)
                b = (b * mod + off).toInt().coerceIn(0, 255)
            }
            val alpha = c.child("alpha")?.attr("val")?.toFloatOrNull()?.div(100_000f)?.let { (it * 255).toInt().coerceIn(0, 255) } ?: 255
            return (alpha shl 24) or (r shl 16) or (g shl 8) or b
        }
    }
}
