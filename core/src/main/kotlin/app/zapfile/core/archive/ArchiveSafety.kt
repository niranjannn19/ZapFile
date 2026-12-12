package app.zapfile.core.archive

/** Thrown when an archive tries something unsafe, like writing outside the folder or unpacking to a giant size. */
class UnsafeArchiveException(message: String) : Exception(message)

/** Rules that keep unpacking safe. Pure Kotlin, so they are easy to test. */
object ArchiveSafety {

    /**
     * Turns a name stored in an archive ("photos/2024/a.jpg") into safe folder and file names.
     * Returns null for names that try to climb out of the folder ("../../etc/x"): the classic "zip slip" trick.
     * Leading slashes and drive letters are dropped, and characters Android cannot use in names become "_".
     */
    fun safePath(name: String): List<String>? {
        val parts = name.replace('\\', '/')
            .split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it != "." }
        if (parts.any { it == ".." }) return null
        val cleaned = parts
            .mapIndexed { index, part -> if (index == 0) part.replace(Regex("^[A-Za-z]:$"), "") else part }
            .filter { it.isNotEmpty() }
            .map { it.replace(Regex("[\\p{Cntrl}:*?\"<>|]"), "_").take(MAX_NAME) }
        return cleaned.ifEmpty { null }
    }

    private const val MAX_NAME = 200
}

/**
 * Keeps count while unpacking, to stop "zip bombs": tiny archives that would unpack to gigabytes.
 * Unpacking stops if it passes [maxTotalBytes], or if it is both over [bombFloorBytes] and more than
 * [maxRatio] times bigger than the archive itself, or if there are more than [maxEntries] files.
 */
class ExtractionBudget(
    private val archiveBytes: Long,
    private val maxTotalBytes: Long = 8L * 1024 * 1024 * 1024,
    private val maxEntries: Int = 20_000,
    private val maxRatio: Long = 100,
    private val bombFloorBytes: Long = 1024L * 1024 * 1024,
) {
    var totalBytes = 0L
        private set
    var entries = 0
        private set

    fun countEntry() {
        entries++
        if (entries > maxEntries) throw UnsafeArchiveException("Too many files in this archive")
    }

    fun countBytes(bytes: Long) {
        totalBytes += bytes
        if (totalBytes > maxTotalBytes) throw UnsafeArchiveException("This archive unpacks to far too much data")
        if (totalBytes > bombFloorBytes && totalBytes > archiveBytes.coerceAtLeast(1) * maxRatio) {
            throw UnsafeArchiveException("This archive unpacks to far too much data for its size")
        }
    }
}

/** Gives every file in a new archive a different name: "photo.jpg", "photo (1).jpg"... */
class EntryNames {
    private val used = HashSet<String>()

    fun next(fileName: String): String {
        val clean = ArchiveSafety.safePath(fileName)?.last() ?: "file"
        if (used.add(clean.lowercase())) return clean
        val base = clean.substringBeforeLast('.', clean)
        val ending = clean.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var number = 1
        while (!used.add("$base ($number)$ending".lowercase())) number++
        return "$base ($number)$ending"
    }
}
