package app.zapfile.core.model

/** The ten categories shown on the Home screen and in All Tools. */
enum class ToolCategory {
    DOCUMENTS, IMAGES, AUDIO, VIDEO, EBOOKS, ARCHIVES, PDF_TOOLS, CAD_3D, DATA, MORE
}

/** A family of similar formats. Lets people search "photo" or "video" instead of one exact format. */
enum class FormatFamily(val id: String, val label: String, val category: ToolCategory) {
    DOCUMENT("document", "Document", ToolCategory.DOCUMENTS),
    IMAGE("image", "Image", ToolCategory.IMAGES),
    AUDIO("audio", "Audio", ToolCategory.AUDIO),
    VIDEO("video", "Video", ToolCategory.VIDEO),
    ARCHIVE("archive", "Archive", ToolCategory.ARCHIVES),
    SPREADSHEET("spreadsheet", "Spreadsheet", ToolCategory.DATA),
    EBOOK("ebook", "eBook", ToolCategory.EBOOKS),
}

/**
 * Every file type the app knows about.
 *
 * To add a new format: add one line here, then mention it in a plugin's routes.
 * It then shows up in search, All Tools and the "convert to" list by itself.
 */
enum class FileFormat(
    /** Short name used in tool ids and search, e.g. "jpg". */
    val id: String,
    /** Name shown to people, e.g. "Word". */
    val label: String,
    /** Plain-language description, e.g. "iPhone photo". */
    val description: String,
    val family: FormatFamily,
    /** File endings without the dot. The first one is used when saving. */
    val extensions: List<String>,
    val mimeTypes: List<String>,
    /** Oldest Android version (API level) that can open this format at all. 28 = Android 9. */
    val minSdkToRead: Int = 26,
) {
    PDF("pdf", "PDF", "PDF document", FormatFamily.DOCUMENT, listOf("pdf"), listOf("application/pdf")),
    DOCX(
        "docx", "Word", "Word document", FormatFamily.DOCUMENT, listOf("docx"),
        listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
    ),

    TXT("txt", "Text", "Text file", FormatFamily.DOCUMENT, listOf("txt"), listOf("text/plain")),
    HTML("html", "Web page", "Web page (HTML)", FormatFamily.DOCUMENT, listOf("html", "htm"), listOf("text/html", "application/xhtml+xml")),
    PPTX(
        "pptx", "PowerPoint", "PowerPoint slides", FormatFamily.DOCUMENT, listOf("pptx"),
        listOf("application/vnd.openxmlformats-officedocument.presentationml.presentation"),
    ),
    XLSX(
        "xlsx", "Excel", "Excel spreadsheet", FormatFamily.SPREADSHEET, listOf("xlsx"),
        listOf("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"),
    ),
    CSV("csv", "CSV", "CSV table", FormatFamily.SPREADSHEET, listOf("csv"), listOf("text/csv", "text/comma-separated-values", "application/csv")),
    EPUB("epub", "EPUB", "EPUB eBook", FormatFamily.EBOOK, listOf("epub"), listOf("application/epub+zip")),

    JPG("jpg", "JPG", "JPG photo", FormatFamily.IMAGE, listOf("jpg", "jpeg"), listOf("image/jpeg")),
    PNG("png", "PNG", "PNG image", FormatFamily.IMAGE, listOf("png"), listOf("image/png")),
    HEIC("heic", "HEIC", "iPhone photo", FormatFamily.IMAGE, listOf("heic", "heif"), listOf("image/heic", "image/heif"), minSdkToRead = 28),
    WEBP("webp", "WebP", "WebP image", FormatFamily.IMAGE, listOf("webp"), listOf("image/webp")),
    BMP("bmp", "BMP", "BMP bitmap image", FormatFamily.IMAGE, listOf("bmp", "dib"), listOf("image/bmp", "image/x-ms-bmp")),
    GIF("gif", "GIF", "GIF image", FormatFamily.IMAGE, listOf("gif"), listOf("image/gif")),
    SVG("svg", "SVG", "SVG vector image", FormatFamily.IMAGE, listOf("svg"), listOf("image/svg+xml")),
    AVIF("avif", "AVIF", "AVIF image", FormatFamily.IMAGE, listOf("avif"), listOf("image/avif"), minSdkToRead = 31),

    MP3("mp3", "MP3", "MP3 audio", FormatFamily.AUDIO, listOf("mp3"), listOf("audio/mpeg")),
    M4A("m4a", "M4A", "M4A audio", FormatFamily.AUDIO, listOf("m4a", "m4b"), listOf("audio/mp4", "audio/x-m4a", "audio/m4a")),
    WAV("wav", "WAV", "WAV audio", FormatFamily.AUDIO, listOf("wav"), listOf("audio/wav", "audio/x-wav", "audio/vnd.wave")),
    FLAC("flac", "FLAC", "FLAC lossless audio", FormatFamily.AUDIO, listOf("flac"), listOf("audio/flac", "audio/x-flac")),
    OGG("ogg", "OGG", "OGG Vorbis audio", FormatFamily.AUDIO, listOf("ogg", "oga"), listOf("audio/ogg", "audio/vorbis")),
    OPUS("opus", "Opus", "Opus audio", FormatFamily.AUDIO, listOf("opus"), listOf("audio/opus")),
    AMR("amr", "AMR", "AMR voice recording", FormatFamily.AUDIO, listOf("amr"), listOf("audio/amr", "audio/3gpp")),
    AAC("aac", "AAC", "AAC audio", FormatFamily.AUDIO, listOf("aac"), listOf("audio/aac", "audio/aacp")),

    MP4("mp4", "MP4", "MP4 video", FormatFamily.VIDEO, listOf("mp4", "m4v"), listOf("video/mp4")),
    MOV("mov", "MOV", "QuickTime video", FormatFamily.VIDEO, listOf("mov"), listOf("video/quicktime")),
    MKV("mkv", "MKV", "MKV video", FormatFamily.VIDEO, listOf("mkv"), listOf("video/x-matroska")),
    WEBM("webm", "WebM", "WebM video", FormatFamily.VIDEO, listOf("webm"), listOf("video/webm")),
    THREE_GP("3gp", "3GP", "3GP video", FormatFamily.VIDEO, listOf("3gp"), listOf("video/3gpp")),
    AVI("avi", "AVI", "AVI video", FormatFamily.VIDEO, listOf("avi"), listOf("video/x-msvideo", "video/avi")),

    ZIP("zip", "ZIP", "ZIP archive", FormatFamily.ARCHIVE, listOf("zip"), listOf("application/zip", "application/x-zip-compressed")),
    SEVEN_Z("7z", "7Z", "7-Zip archive", FormatFamily.ARCHIVE, listOf("7z"), listOf("application/x-7z-compressed")),
    TAR("tar", "TAR", "TAR archive", FormatFamily.ARCHIVE, listOf("tar"), listOf("application/x-tar")),
    TAR_GZ("tar.gz", "TAR.GZ", "TAR.GZ archive", FormatFamily.ARCHIVE, listOf("tar.gz", "tgz"), listOf("application/x-compressed-tar", "application/x-gtar")),
    GZ("gz", "GZ", "GZip compressed file", FormatFamily.ARCHIVE, listOf("gz"), listOf("application/gzip", "application/x-gzip"));

    companion object {
        /** Finds a format from a file ending such as "JPEG" or ".jpg". Returns null if unknown. */
        fun fromExtension(extension: String): FileFormat? {
            // "tar.gz" is one ending made of two parts.
            val clean = extension.trim().removePrefix(".").lowercase().let { if (it.endsWith("tar.gz")) "tar.gz" else it }
            return entries.firstOrNull { clean in it.extensions }
        }

        fun fromMimeType(mimeType: String): FileFormat? {
            val clean = mimeType.trim().lowercase()
            return entries.firstOrNull { clean in it.mimeTypes }
        }
    }
}
