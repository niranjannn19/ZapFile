package app.zapfile.core.pdf

/** The result of reading what someone typed in a "pages" box. */
sealed interface PageSelection {
    /** Each group is one list of page numbers (1 = first page), in the order typed. */
    data class Ok(val groups: List<List<Int>>) : PageSelection {
        /** All the pages, one after another, without repeats. */
        val pages: List<Int> get() = groups.flatten().distinct()
    }

    /**
     * What is wrong, as a [code] the app turns into translated text, with the numbers or words
     * that go into it. [message] is the same text in English.
     */
    data class Problem(val code: ProblemCode, val args: List<Any> = emptyList()) : PageSelection {
        val message: String get() = code.english(args)
    }
}

/** Every kind of problem a tool's choices can have before it starts. */
enum class ProblemCode {
    TYPE_PAGES, PAGES_START_AT_ONE, PAGE_MISSING, LOW_TO_HIGH, NOT_A_NUMBER,
    DELETE_EVERY_PAGE, ONE_PAGE_SPLIT, ARRANGE_FIRST, PICTURE_TOO_LARGE, FACTOR_TOO_LARGE;

    fun english(args: List<Any>): String = when (this) {
        TYPE_PAGES -> "Type the pages you want, like 1-3, 5"
        PAGES_START_AT_ONE -> "Pages start at 1"
        PAGE_MISSING -> "Page ${args[0]} doesn't exist: this PDF has ${args[1]} ${if (args[1] == 1) "page" else "pages"}"
        LOW_TO_HIGH -> "Write ranges from low to high, like ${args[0]}-${args[1]}"
        NOT_A_NUMBER -> "\"${args[0]}\" isn't a page number. Use numbers like 1-3, 5"
        DELETE_EVERY_PAGE -> "You can't delete every page: a PDF needs at least one page."
        ONE_PAGE_SPLIT -> "This PDF has only one page, so there is nothing to split."
        ARRANGE_FIRST -> "Tap \"Arrange pages\" to move, turn or remove pages first."
        PICTURE_TOO_LARGE -> "This picture is already very large (${args[0]} × ${args[1]}). " +
            "Enlarging it would need more memory than a phone can safely use."
        FACTOR_TOO_LARGE -> "${args[0]}× would be too large for your phone's memory. Choose ${args[1]}× or less."
    }
}

/**
 * Reads page lists like "1-3, 5, 8-10". Each part between commas is one group,
 * which is what Split PDF uses to make one file per part.
 * "8-" means "page 8 to the end", and "last" or "end" means the last page.
 */
object PageRanges {

    fun parse(text: String, pageCount: Int): PageSelection {
        val parts = text.split(',', ';').map { it.trim() }.filter { it.isNotEmpty() }
        if (parts.isEmpty()) return PageSelection.Problem(ProblemCode.TYPE_PAGES)
        val groups = mutableListOf<List<Int>>()
        for (part in parts) {
            val group = parsePart(part.replace(" ", "").lowercase(), pageCount)
            if (group is PageSelection.Problem) return group
            groups += (group as PageSelection.Ok).groups.single()
        }
        return PageSelection.Ok(groups)
    }

    private fun parsePart(part: String, pageCount: Int): PageSelection {
        fun number(value: String): Int? = when (value) {
            "last", "end" -> pageCount
            else -> value.toIntOrNull()
        }
        val dash = part.indexOfAny(charArrayOf('-', '–', '—'))
        val (first, last) = if (dash >= 0) {
            val from = part.substring(0, dash)
            val to = part.substring(dash + 1)
            val start = if (from.isEmpty()) 1 else number(from) ?: return notANumber(from)
            val end = if (to.isEmpty()) pageCount else number(to) ?: return notANumber(to)
            start to end
        } else {
            val page = number(part) ?: return notANumber(part)
            page to page
        }
        if (first < 1 || last < 1) return PageSelection.Problem(ProblemCode.PAGES_START_AT_ONE)
        if (first > pageCount || last > pageCount) {
            val missing = maxOf(first, last)
            return PageSelection.Problem(ProblemCode.PAGE_MISSING, listOf(missing, pageCount))
        }
        if (first > last) return PageSelection.Problem(ProblemCode.LOW_TO_HIGH, listOf(last, first))
        return PageSelection.Ok(listOf((first..last).toList()))
    }

    private fun notANumber(value: String) =
        PageSelection.Problem(ProblemCode.NOT_A_NUMBER, listOf(value))

    /** Split every [size] pages: 10 pages every 3 gives 1-3, 4-6, 7-9, 10. */
    fun every(size: Int, pageCount: Int): List<List<Int>> =
        (1..pageCount).chunked(size.coerceAtLeast(1))

    /** Pages NOT in [removed], in order: what is left after Delete Pages. */
    fun remaining(removed: List<Int>, pageCount: Int): List<Int> {
        val gone = removed.toSet()
        return (1..pageCount).filter { it !in gone }
    }
}
