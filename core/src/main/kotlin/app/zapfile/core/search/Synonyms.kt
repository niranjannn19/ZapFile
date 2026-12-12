package app.zapfile.core.search

/**
 * Everyday words mapped to the words the matrix uses.
 * To teach search a new word, add one line here.
 */
object Synonyms {

    /** Words that separate "from" and "to", as in "pdf to word". */
    val separators = setOf("to", "into", "2")

    /** Filler words that carry no meaning for search. */
    val ignored = setOf("a", "an", "the", "my", "file", "files", "convert", "change", "turn", "make", "from", "as", "in", "creator", "converter")

    val words: Map<String, Set<String>> = mapOf(
        // Formats
        "word" to setOf("docx"),
        "doc" to setOf("docx"),
        "jpeg" to setOf("jpg"),
        "heif" to setOf("heic"),
        "iphone" to setOf("heic"),
        "quicktime" to setOf("mov"),
        "bitmap" to setOf("bmp"),
        "wave" to setOf("wav"),
        "vorbis" to setOf("ogg"),
        "voice" to setOf("audio"),
        "recording" to setOf("audio"),
        "animated" to setOf("gif"),
        "animation" to setOf("gif"),
        "meme" to setOf("gif"),
        "xls" to setOf("xlsx"),
        "excel" to setOf("xlsx"),
        "sheet" to setOf("xlsx"),
        "sheets" to setOf("xlsx"),
        "spreadsheets" to setOf("spreadsheet"),
        "table" to setOf("spreadsheet"),
        "ppt" to setOf("pptx"),
        "powerpoint" to setOf("pptx"),
        "slides" to setOf("pptx"),
        "slide" to setOf("pptx"),
        "presentation" to setOf("pptx"),
        "ebooks" to setOf("ebook"),
        "book" to setOf("ebook"),
        "htm" to setOf("html"),
        "webpage" to setOf("html"),
        "web" to setOf("html"),
        "website" to setOf("html"),
        "vector" to setOf("svg"),

        // Families
        "photo" to setOf("image"),
        "photos" to setOf("image"),
        "picture" to setOf("image"),
        "pictures" to setOf("image"),
        "pic" to setOf("image"),
        "images" to setOf("image"),
        "movie" to setOf("video"),
        "clip" to setOf("video"),
        "videos" to setOf("video"),
        "music" to setOf("audio"),
        "song" to setOf("audio"),
        "sound" to setOf("audio"),
        "documents" to setOf("document"),

        // Actions
        "shrink" to setOf("compress"),
        "reduce" to setOf("compress"),
        "smaller" to setOf("compress"),
        "minimize" to setOf("compress"),
        "squeeze" to setOf("compress"),
        "enlarge" to setOf("upscale", "resize"),
        "expand" to setOf("resize"),
        "bigger" to setOf("upscale", "resize"),
        "larger" to setOf("upscale", "resize"),
        "upscaler" to setOf("upscale"),
        "upscaling" to setOf("upscale"),
        "scale" to setOf("resize"),
        "combine" to setOf("merge"),
        "unzip" to setOf("unzip"),
        "unpack" to setOf("unpack"),
        "decompress" to setOf("unzip"),
        "uncompress" to setOf("unzip"),
        "folder" to setOf("archive"),
        "pack" to setOf("archive"),
        "bundle" to setOf("archive"),
        "7zip" to setOf("7z"),
        "tarball" to setOf("tar.gz"),
        "tgz" to setOf("tar.gz"),
        "silent" to setOf("mute"),
        "silence" to setOf("mute"),
        "unmute" to setOf("mute"),
        "join" to setOf("merge"),
        "cut" to setOf("split"),
        "separate" to setOf("split"),
        "divide" to setOf("split"),
        "break" to setOf("split"),
        "page" to setOf("pages"),
        "remove" to setOf("remove", "delete", "mute"),
        "reorder" to setOf("organize"),
        "rearrange" to setOf("organize"),
        "arrange" to setOf("organize"),
        "sort" to setOf("organize"),
        "organise" to setOf("organize"),
        "order" to setOf("organize"),
        "text" to setOf("txt"),
        "notepad" to setOf("txt"),
        "plain" to setOf("txt"),
    )
}
