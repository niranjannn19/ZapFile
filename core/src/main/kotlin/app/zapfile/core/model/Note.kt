package app.zapfile.core.model

/**
 * One honest note shown before converting. The app shows each note from its own
 * translated text (strings.xml); [english] is the same text, used by tests and search.
 */
enum class Note(val english: String) {
    GIF_FIRST_FRAME("Only the first picture of an animated GIF is kept."),
    JPG_NO_TRANSPARENCY("JPG has no transparency. See-through areas become white."),
    BMP_BIG("BMP files are much bigger than other picture formats."),
    SVG_JPG_WHITE("JPG has no transparency, so the background becomes white."),
    SVG_EFFECTS("Most drawings look right; very unusual SVG effects (filters, animation, outside fonts) may be left out."),
    UPSCALE(
        "\"AI\" adds believable detail on your phone, but it can invent small details and may smooth textures; " +
            "faces and text may look slightly different. \"Fast\" only makes the picture bigger and a little crisper. " +
            "Very large results are limited so your phone doesn't run out of memory.",
    ),
    PDF_TO_IMAGES(
        "Each page becomes one picture, so the words in it can't be selected or edited. " +
            "A PDF with several pages gives several pictures, in a ZIP or a folder you choose.",
    ),
    PDF_TO_DOCX(
        "\"Editable text\" keeps the words, headings, lists and pictures so you can edit them; " +
            "tables, columns and the exact layout are not kept. \"Keep exact look\" makes each page a picture: " +
            "it looks the same, but the words can't be edited.",
    ),
    PDF_TO_TXT(
        "Only the words are kept, as plain text: no pictures, fonts or layout. " +
            "Scanned PDFs have no words inside, so they give no text.",
    ),
    TXT_TO_PDF("Plain text only: the words are kept with their lines and paragraphs; there is no bold or colour in a text file."),
    HTML_TO_PDF(
        "The page is drawn on your phone with internet switched off, so pictures and styles stored online are left out. " +
            "Pages that need JavaScript may look empty or different.",
    ),
    PPTX_TO_PDF(
        "Simple slides look fine: text, pictures, shapes and background colours. " +
            "Themes, charts, SmartArt, animations and special fonts won't be exact.",
    ),
    EPUB_TO_PDF(
        "Chapters, pictures and simple styles are kept, on A4 pages. Fancy layouts and special fonts may look different. " +
            "Books with DRM copy protection can't be opened.",
    ),
    DOCX_TO_PDF(
        "Simple documents convert well: text, headings, lists, simple tables and pictures. " +
            "Complex layouts, columns, special fonts, text boxes and charts may look different.",
    ),
    WAV_LARGE("WAV files are very large: about 10 MB for every minute of sound."),
    SUBTITLES_DROPPED("Subtitles and extra sound tracks are not kept."),
    AVI_OLD("Some older AVI videos use formats this phone can't play. Subtitles are not kept."),
    COMPRESS_VIDEO("Smaller videos lose some sharpness. Choose a higher quality to keep more detail."),
    ARCHIVE_PASSWORD("Password-protected archives and RAR files can't be opened yet."),
    XLSX_TO_CSV("CSV holds one sheet of plain values: formatting, formulas (their results are kept), charts and pictures are not kept."),
    XLSX_TO_PDF("The values are printed as a clean table. Colours, merged cells, charts and pictures are not kept."),
    PDF_TO_XLSX(
        "Works for simple tables: words are put into rows and columns by where they sit on the page. " +
            "Complicated tables may need tidying, and scanned PDFs have no text to take out.",
    ),
    VIDEO_TO_GIF("GIFs have no sound and at most 256 colours, and they get big quickly: keep them short and small."),
    GIF_TO_MP4("The animation keeps its timing; MP4 files are usually much smaller than GIFs. See-through parts become white."),
}

/** All notes as one English paragraph, or null when there are none. */
fun List<Note>.english(): String? = joinToString(" ") { it.english }.ifEmpty { null }
