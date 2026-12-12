package app.zapfile.core.sheet

import app.zapfile.core.ooxml.Zipped
import app.zapfile.core.ooxml.ZippedFileException
import app.zapfile.core.ooxml.attr
import app.zapfile.core.ooxml.child
import app.zapfile.core.ooxml.childElements
import app.zapfile.core.ooxml.elements
import app.zapfile.core.ooxml.relationId
import java.io.InputStream
import java.io.OutputStream
import java.math.BigDecimal
import java.math.MathContext
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** What kind of value a cell holds. */
enum class CellType { EMPTY, TEXT, NUMBER, BOOLEAN, DATE }

/**
 * One cell. [text] is what people see (numbers and dates already written out nicely);
 * [number] is the real value for numbers and dates.
 */
data class Cell(val text: String, val type: CellType = CellType.TEXT, val number: Double? = null) {
    companion object {
        val EMPTY = Cell("", CellType.EMPTY)
        fun number(value: Double) = Cell(Numbers.show(value), CellType.NUMBER, value)
    }
}

data class Sheet(val name: String, val rows: List<List<Cell>>) {
    val columnCount: Int get() = rows.maxOfOrNull { it.size } ?: 0
}

data class Workbook(val sheets: List<Sheet>)

/** Writing numbers the way people expect: 3 not 3.0, 0.1 not 0.1000000000000000055. */
object Numbers {
    fun show(value: Double): String {
        if (value.isNaN() || value.isInfinite()) return value.toString()
        if (value == Math.rint(value) && kotlin.math.abs(value) < 1e15) return value.toLong().toString()
        return BigDecimal(value).round(MathContext(12)).stripTrailingZeros().toPlainString()
    }

    private val plainNumber = Regex("^[+-]?(\\d{1,3}(,\\d{3})+|\\d+)(\\.\\d+)?$")

    /**
     * Reads text that is clearly a number ("12", "-3.5", "1,234.50"). Leading zeros ("007") and very long
     * digit strings (phone numbers, card numbers) stay text, so nothing is lost.
     */
    fun parse(text: String): Double? {
        val t = text.trim()
        if (t.isEmpty() || !plainNumber.matches(t)) return null
        val digits = t.trimStart('+', '-')
        if (digits.length > 1 && digits.startsWith("0") && !digits.startsWith("0.")) return null
        if (digits.count { it.isDigit() } > 15) return null
        return t.replace(",", "").toDoubleOrNull()
    }
}

/** CSV files: reading (with automatic separator) and writing. */
object Csv {

    /** The separator used most consistently in the first lines: comma, semicolon or tab. */
    fun detectDelimiter(text: String): Char {
        val lines = text.lineSequence().filter { it.isNotBlank() }.take(20).toList()
        if (lines.isEmpty()) return ','
        return listOf(',', ';', '\t').maxBy { d ->
            val counts = lines.map { line -> countOutsideQuotes(line, d) }
            val first = counts.first()
            // Same count on every line is a strong sign; more columns break ties.
            (if (first > 0 && counts.all { it == first }) 1000 else 0) + counts.sum()
        }
    }

    private fun countOutsideQuotes(line: String, d: Char): Int {
        var quoted = false
        var count = 0
        for (c in line) {
            if (c == '"') quoted = !quoted else if (c == d && !quoted) count++
        }
        return count
    }

    /** Reads CSV text (quotes, doubled quotes and line breaks inside quotes are handled). */
    fun parse(text: String, delimiter: Char = detectDelimiter(text), maxCells: Int = 5_000_000): List<List<String>> {
        val body = text.removePrefix("﻿")
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var cells = 0
        var i = 0
        while (i < body.length) {
            val c = body[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < body.length && body[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                delimiter -> { row += cell.toString(); cell.setLength(0); cells++ }
                '\r' -> Unit
                '\n' -> {
                    row += cell.toString(); cell.setLength(0); cells++
                    rows += row; row = ArrayList()
                }
                else -> cell.append(c)
            }
            if (cells > maxCells) throw ZippedFileException("This table is too big")
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }

    fun toSheet(text: String, name: String = "Sheet1"): Sheet = Sheet(name, parse(text).map { row ->
        row.map { value ->
            when {
                value.isEmpty() -> Cell.EMPTY
                else -> Numbers.parse(value)?.let { Cell(value.trim(), CellType.NUMBER, it) } ?: Cell(value)
            }
        }
    })

    /** Writes CSV with a byte order mark, so Excel opens accents and other scripts correctly. */
    fun write(sheet: Sheet, out: OutputStream, delimiter: Char = ',') {
        val writer = out.bufferedWriter(Charsets.UTF_8)
        writer.write("﻿")
        for (row in sheet.rows) {
            writer.write(row.joinToString(delimiter.toString()) { quote(it.text, delimiter) })
            writer.write("\r\n")
        }
        writer.flush()
    }

    private fun quote(value: String, delimiter: Char): String =
        if (value.any { it == delimiter || it == '"' || it == '\n' || it == '\r' } || value != value.trim()) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else value
}

/** Reads .xlsx files: every sheet, with the values people see (formulas give their saved results). */
object XlsxReader {

    const val MAX_CELLS = 3_000_000

    fun read(input: InputStream): Workbook {
        val parts = Zipped.unzip(input) { it.startsWith("xl/") && (it.endsWith(".xml") || it.endsWith(".rels")) }
        val workbook = parts["xl/workbook.xml"] ?: throw ZippedFileException("This is not an Excel file")
        val relations = Zipped.relations(parts["xl/_rels/workbook.xml.rels"], "xl/workbook.xml")
        val shared = sharedStrings(parts["xl/sharedStrings.xml"])
        val dateStyles = dateStyles(parts["xl/styles.xml"])
        val date1904 = Zipped.parse(workbook).documentElement.elements("workbookPr").firstOrNull()?.attr("date1904")
            ?.let { it == "1" || it == "true" } == true
        var cells = 0
        val sheets = Zipped.parse(workbook).documentElement.elements("sheet").mapNotNull { element ->
            val name = element.attr("name") ?: "Sheet"
            val id = element.relationId() ?: element.attr("id") ?: return@mapNotNull null
            val part = relations[id]?.let { parts[it] } ?: return@mapNotNull null
            Sheet(name, readSheet(part, shared, dateStyles, date1904) { cells++ ; if (cells > MAX_CELLS) throw ZippedFileException("This spreadsheet is too big") })
        }
        if (sheets.isEmpty()) throw ZippedFileException("This Excel file has no sheets")
        return Workbook(sheets)
    }

    /** Just the sheet names, quickly (for the "which sheet" choice). */
    fun sheetNames(input: InputStream): List<String> {
        val parts = Zipped.unzip(input) { it == "xl/workbook.xml" }
        return Zipped.parse(parts.getValue("xl/workbook.xml")).documentElement.elements("sheet").map { it.attr("name") ?: "Sheet" }
    }

    private fun readSheet(xml: ByteArray, shared: List<String>, dateStyles: Set<Int>, date1904: Boolean, count: () -> Unit): List<List<Cell>> {
        val rows = ArrayList<List<Cell>>()
        val data = Zipped.parse(xml).documentElement.elements("sheetData").firstOrNull() ?: return rows
        for (row in data.childElements().filter { it.localName == "row" }) {
            val rowIndex = (row.attr("r")?.toIntOrNull() ?: (rows.size + 1)) - 1
            if (rowIndex > 1_048_576) break
            while (rows.size < rowIndex) rows.add(emptyList()) // empty rows are kept, so the table keeps its shape
            val cells = ArrayList<Cell>()
            for (c in row.childElements().filter { it.localName == "c" }) {
                count()
                val column = c.attr("r")?.let { columnIndex(it) } ?: cells.size
                if (column > 16_384) continue
                while (cells.size < column) cells += Cell.EMPTY
                cells += cellValue(c, shared, dateStyles, date1904)
            }
            rows += cells.dropLastWhile { it.type == CellType.EMPTY }
        }
        return rows.dropLastWhile { it.isEmpty() }
    }

    private fun cellValue(c: org.w3c.dom.Element, shared: List<String>, dateStyles: Set<Int>, date1904: Boolean): Cell {
        val type = c.attr("t")
        val value = c.child("v")?.textContent
        return when (type) {
            "s" -> value?.trim()?.toIntOrNull()?.let { shared.getOrNull(it) }?.let { Cell(it) } ?: Cell.EMPTY
            "inlineStr" -> Cell(c.child("is")?.let { richText(it) } ?: "")
            "str" -> Cell(value ?: "")
            "b" -> Cell(if (value?.trim() == "1") "TRUE" else "FALSE", CellType.BOOLEAN)
            "e" -> Cell(value ?: "#ERROR")
            else -> {
                val number = value?.trim()?.toDoubleOrNull() ?: return Cell.EMPTY
                val style = c.attr("s")?.toIntOrNull() ?: 0
                if (style in dateStyles) Cell(Dates.show(number, date1904), CellType.DATE, number) else Cell.number(number)
            }
        }
    }

    /** "C12" -> 2 (columns start at 0). */
    fun columnIndex(reference: String): Int {
        var index = 0
        for (ch in reference) {
            if (!ch.isLetter()) break
            index = index * 26 + (ch.uppercaseChar() - 'A' + 1)
        }
        return index - 1
    }

    private fun sharedStrings(xml: ByteArray?): List<String> {
        xml ?: return emptyList()
        return Zipped.parse(xml).documentElement.childElements().filter { it.localName == "si" }.map { richText(it) }
    }

    /** Text from <t> pieces, skipping the phonetic hints Japanese files carry (<rPh>). */
    private fun richText(element: org.w3c.dom.Element): String = buildString {
        for (t in element.elements("t")) {
            if (t.parentNode?.localName == "rPh") continue
            append(t.textContent)
        }
    }

    /** Which cell styles show dates: built-in date formats and custom ones with day/month/year/hour codes. */
    private fun dateStyles(xml: ByteArray?): Set<Int> {
        xml ?: return emptySet()
        val root = Zipped.parse(xml).documentElement
        val custom = root.elements("numFmt").associate { (it.attr("numFmtId")?.toIntOrNull() ?: -1) to (it.attr("formatCode") ?: "") }
        val xfs = root.elements("cellXfs").firstOrNull()?.childElements()?.filter { it.localName == "xf" } ?: return emptySet()
        return xfs.indices.filter { i ->
            val id = xfs[i].attr("numFmtId")?.toIntOrNull() ?: 0
            id in 14..22 || id in 45..47 || custom[id]?.let { Dates.isDateFormat(it) } == true
        }.toSet()
    }
}

/** Excel stores dates as days since 30 December 1899 (or 1 January 1904 in old Mac files). */
object Dates {
    fun show(serial: Double, date1904: Boolean = false): String {
        val base = if (date1904) LocalDate.of(1904, 1, 1) else LocalDate.of(1899, 12, 30)
        val days = kotlin.math.floor(serial).toLong()
        val seconds = Math.round((serial - days) * 86_400)
        val time = LocalDateTime.of(base.plusDays(days), java.time.LocalTime.MIDNIGHT).plusSeconds(seconds)
        return when {
            seconds == 0L -> time.toLocalDate().toString()
            time.second == 0 -> "%s %02d:%02d".format(time.toLocalDate(), time.hour, time.minute)
            else -> "%s %02d:%02d:%02d".format(time.toLocalDate(), time.hour, time.minute, time.second)
        }
    }

    /** True for number formats like "dd/mm/yyyy" or "h:mm", ignoring text in quotes and colour codes. */
    fun isDateFormat(code: String): Boolean {
        val plain = code.replace(Regex("\"[^\"]*\"|\\[[^\\]]*\\]|\\\\."), "").lowercase()
        if (plain.contains("general")) return false
        return plain.any { it == 'd' || it == 'y' || it == 'h' || it == 's' } || plain.contains("mm")
    }
}

/** Writes simple, valid .xlsx files that Excel, Google Sheets and LibreOffice open. */
object XlsxWriter {

    fun write(workbook: Workbook, out: OutputStream) {
        val names = uniqueNames(workbook.sheets.map { it.name })
        ZipOutputStream(out).use { zip ->
            fun put(name: String, text: String) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            put("[Content_Types].xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">""")
                append("""<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>""")
                append("""<Default Extension="xml" ContentType="application/xml"/>""")
                append("""<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>""")
                append("""<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""")
                names.indices.forEach {
                    append("""<Override PartName="/xl/worksheets/sheet${it + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>""")
                }
                append("</Types>")
            })
            put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>""")
            put("xl/workbook.xml", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
                append("""<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""")
                names.forEachIndexed { i, name -> append("""<sheet name="${escape(name)}" sheetId="${i + 1}" r:id="rId${i + 1}"/>""") }
                append("</sheets></workbook>")
            })
            put("xl/_rels/workbook.xml.rels", buildString {
                append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""")
                names.indices.forEach {
                    append("""<Relationship Id="rId${it + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${it + 1}.xml"/>""")
                }
                append("""<Relationship Id="rId${names.size + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>""")
                append("</Relationships>")
            })
            // Style 0: normal; style 1: date (yyyy-mm-dd).
            put("xl/styles.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><fonts count="1"><font><sz val="11"/><name val="Calibri"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><borders count="1"><border/></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/><xf numFmtId="14" fontId="0" fillId="0" borderId="0" xfId="0" applyNumberFormat="1"/></cellXfs></styleSheet>""")
            workbook.sheets.forEachIndexed { i, sheet ->
                zip.putNextEntry(ZipEntry("xl/worksheets/sheet${i + 1}.xml"))
                val w = zip.bufferedWriter(Charsets.UTF_8)
                w.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""")
                sheet.rows.forEachIndexed { r, row ->
                    if (row.all { it.type == CellType.EMPTY }) return@forEachIndexed
                    w.write("""<row r="${r + 1}">""")
                    row.forEachIndexed { c, cell ->
                        val ref = columnName(c) + (r + 1)
                        when (cell.type) {
                            CellType.EMPTY -> Unit
                            CellType.NUMBER -> w.write("""<c r="$ref"><v>${Numbers.show(cell.number ?: 0.0)}</v></c>""")
                            CellType.DATE -> w.write("""<c r="$ref" s="1"><v>${cell.number ?: 0.0}</v></c>""")
                            CellType.BOOLEAN -> w.write("""<c r="$ref" t="b"><v>${if (cell.text.equals("true", true)) 1 else 0}</v></c>""")
                            CellType.TEXT -> w.write("""<c r="$ref" t="inlineStr"><is><t xml:space="preserve">${escape(cell.text)}</t></is></c>""")
                        }
                    }
                    w.write("</row>")
                }
                w.write("</sheetData></worksheet>")
                w.flush()
                zip.closeEntry()
            }
        }
    }

    /** 0 -> A, 25 -> Z, 26 -> AA. */
    fun columnName(index: Int): String {
        var n = index + 1
        val sb = StringBuilder()
        while (n > 0) {
            val rem = (n - 1) % 26
            sb.append('A' + rem)
            n = (n - 1) / 26
        }
        return sb.reverse().toString()
    }

    /** Excel sheet names: at most 31 characters, none of []:*?/\ and all different. */
    fun uniqueNames(names: List<String>): List<String> {
        val used = HashSet<String>()
        return names.mapIndexed { i, raw ->
            val clean = raw.replace(Regex("[\\[\\]:*?/\\\\]"), " ").trim().ifEmpty { "Sheet${i + 1}" }.take(31)
            var name = clean
            var n = 2
            while (!used.add(name.lowercase())) name = clean.take(31 - " ($n)".length) + " (${n++})"
            name
        }
    }

    /** Removes characters XML can't hold and escapes the rest. */
    fun escape(text: String): String = buildString {
        for (c in text) {
            when {
                c == '&' -> append("&amp;")
                c == '<' -> append("&lt;")
                c == '>' -> append("&gt;")
                c == '"' -> append("&quot;")
                c == '\t' || c == '\n' || c == '\r' -> append(c)
                c < ' ' -> Unit
                else -> append(c)
            }
        }
    }
}
