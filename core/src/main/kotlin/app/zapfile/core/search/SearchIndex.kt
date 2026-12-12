package app.zapfile.core.search

import app.zapfile.core.model.FileFormat
import app.zapfile.core.model.Tool
import app.zapfile.core.model.ToolKind

/**
 * Instant, forgiving search over every tool in the matrix.
 *
 * - "pdf" finds everything that reads or makes a PDF
 * - "pdf to word" goes straight to that conversion
 * - "heic" lists everything a HEIC photo can become
 * - "shrink photo" understands synonyms, and "wrod" forgives typos
 */
class SearchIndex(tools: List<Tool>) {

    private class Entry(
        val tool: Tool,
        /** Words describing the input, each with how well it describes this tool (0 to 1). */
        val fromTerms: Map<String, Double>,
        val toTerms: Map<String, Double>,
        val actionTerms: Set<String>,
        val position: Int,
    )

    private val indexed: List<Entry> = tools.mapIndexed { index, tool ->
        Entry(
            tool = tool,
            fromTerms = buildMap { tool.inputs.forEach { putAll(termsFor(it, isGroup = tool.inputs.size > 1)) } },
            toTerms = tool.output?.let { termsFor(it, isGroup = false) }.orEmpty(),
            actionTerms = actionTermsFor(tool),
            position = index,
        )
    }

    /** Every word search understands: matrix words plus synonyms. Typos are matched against this. */
    private val vocabulary: Map<String, Set<String>> = buildMap {
        for (entry in indexed) {
            for (term in entry.fromTerms.keys + entry.toTerms.keys + entry.actionTerms) put(term, setOf(term))
        }
        putAll(Synonyms.words)
    }

    fun search(query: String, limit: Int = 30): List<Tool> {
        val words = query.lowercase().split(NOT_A_LETTER_OR_DIGIT).filter { it.isNotBlank() }
        if (words.isEmpty()) return emptyList()

        val separatorAt = words.indexOfFirst { it in Synonyms.separators }
        val before = meaningful(if (separatorAt >= 0) words.subList(0, separatorAt) else words)
        val after = meaningful(if (separatorAt >= 0) words.subList(separatorAt + 1, words.size) else emptyList())

        // "X to Y": words before "to" must describe the input, words after it the output.
        if (before.isNotEmpty() && after.isNotEmpty()) {
            val directed = rank { entry ->
                val left = scoreAll(before) { term -> if (term in entry.actionTerms) 1.0 else entry.fromTerms[term] ?: 0.0 }
                val right = scoreAll(after) { term -> entry.toTerms[term] ?: 0.0 }
                if (left == null || right == null) null else left + right
            }
            if (directed.isNotEmpty()) return directed.take(limit)
        }

        // Otherwise every word must match something about the tool.
        val all = before + after
        if (all.isEmpty()) return emptyList()
        return rank { entry ->
            scoreAll(all) { term ->
                maxOf(
                    (entry.fromTerms[term] ?: 0.0) * 1.2, // what a file can become is listed first
                    if (term in entry.actionTerms) 1.1 else 0.0,
                    entry.toTerms[term] ?: 0.0,
                )
            }
        }.take(limit)
    }

    private fun meaningful(words: List<String>): List<Map<String, Double>> =
        words.filter { it !in Synonyms.ignored && it !in Synonyms.separators }.map { understand(it) }

    /**
     * Turns one typed word into matrix words with a confidence:
     * 1.0 exact, 0.7 the start of a word ("comp" for "compress"), 0.5 a typo.
     */
    private fun understand(word: String): Map<String, Double> {
        vocabulary[word]?.let { exact -> return exact.associateWith { 1.0 } }

        val result = HashMap<String, Double>()
        for ((known, terms) in vocabulary) {
            if (known.startsWith(word)) terms.forEach { result[it] = maxOf(result[it] ?: 0.0, 0.7) }
        }
        if (result.isNotEmpty()) return result

        val allowed = TextDistance.allowedTypos(word.length)
        if (allowed > 0) {
            for ((known, terms) in vocabulary) {
                if (kotlin.math.abs(known.length - word.length) > allowed) continue
                if (TextDistance.editDistance(word, known) <= allowed) {
                    terms.forEach { result[it] = maxOf(result[it] ?: 0.0, 0.5) }
                }
            }
        }
        return result
    }

    /** Adds up the best match for each typed word. Returns null if any word matches nothing. */
    private fun scoreAll(words: List<Map<String, Double>>, weight: (String) -> Double): Double? {
        var total = 0.0
        for (word in words) {
            val best = word.maxOfOrNull { (term, confidence) -> confidence * weight(term) } ?: 0.0
            if (best <= 0.0) return null
            total += best
        }
        return total
    }

    private fun rank(score: (Entry) -> Double?): List<Tool> =
        indexed.mapNotNull { entry -> score(entry)?.let { entry to it } }
            .sortedWith(
                compareByDescending<Pair<Entry, Double>> { it.second }
                    .thenBy { it.first.tool.inputs.size } // exact conversions before group tools
                    .thenBy { it.first.position },
            )
            .map { it.first.tool }

    /**
     * "jpg" describes "JPG to PNG" best, while "image" describes the group tool "Image to PDF" best.
     * That way typing a family word lists the group tool first, and a format lists the exact tool first.
     */
    private fun termsFor(format: FileFormat, isGroup: Boolean): Map<String, Double> = buildMap {
        val exact = if (isGroup) 0.9 else 1.0
        put(format.id, exact)
        format.extensions.forEach { put(it, exact) }
        put(format.family.id, if (isGroup) 1.0 else 0.9)
    }

    private fun actionTermsFor(tool: Tool): Set<String> = buildSet {
        when (tool.kind) {
            ToolKind.CONVERT -> Unit
            ToolKind.COMPRESS -> add("compress")
            ToolKind.MERGE -> add("merge")
            ToolKind.RESIZE -> add("resize")
            ToolKind.ROTATE -> add("rotate")
            ToolKind.MUTE -> add("mute")
            ToolKind.ARCHIVE -> addAll(listOf("archive", "create"))
            ToolKind.EXTRACT -> add("extract")
            ToolKind.PAGES -> add("pages")
            ToolKind.UPSCALE -> add("upscale")
        }
        addAll(tool.keywords.map { it.lowercase() })
    }

    private companion object {
        val NOT_A_LETTER_OR_DIGIT = Regex("[^\\p{L}\\p{N}]+")
    }
}
