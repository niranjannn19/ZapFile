package app.zapfile.core.search

/** Measures how different two words are, so typos like "wrod" can still find "word". */
object TextDistance {

    /**
     * The number of single-letter edits (add, remove, replace, or swap two neighbours)
     * needed to turn [a] into [b]. "pfd" to "pdf" is 1.
     */
    fun editDistance(a: String, b: String): Int {
        if (a == b) return 0
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length

        var twoBack = IntArray(b.length + 1)
        var previous = IntArray(b.length + 1) { it }
        var current = IntArray(b.length + 1)

        for (i in 1..a.length) {
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                var best = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
                val swapped = i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]
                if (swapped) best = minOf(best, twoBack[j - 2] + 1)
                current[j] = best
            }
            val spare = twoBack
            twoBack = previous
            previous = current
            current = spare
        }
        return previous[b.length]
    }

    /** How many typos we forgive for a word of this length. Short words must be nearly right. */
    fun allowedTypos(wordLength: Int): Int = when {
        wordLength < 3 -> 0
        wordLength < 7 -> 1
        else -> 2
    }
}
