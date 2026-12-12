package app.zapfile.core.options

import kotlin.math.max
import kotlin.math.min

/** Where one picture goes on one PDF page. All numbers are in points (72 points = 1 inch). */
data class Placement(
    val pageWidth: Float,
    val pageHeight: Float,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
)

/** Works out page sizes for "Image to PDF". */
object PdfLayout {
    const val A4_SHORT = 595f
    const val A4_LONG = 842f

    /** Puts a picture of [imageWidth] x [imageHeight] pixels on a page, centred and as big as fits. */
    fun place(imageWidth: Int, imageHeight: Int, options: ConversionOptions): Placement {
        val margin = options.pageMargin.points
        val wide = imageWidth > imageHeight
        val (pageWidth, pageHeight) = when (options.pageSize) {
            PageSize.A4 -> {
                val landscape = when (options.pageOrientation) {
                    PageOrientation.AUTO -> wide
                    PageOrientation.PORTRAIT -> false
                    PageOrientation.LANDSCAPE -> true
                }
                if (landscape) A4_LONG to A4_SHORT else A4_SHORT to A4_LONG
            }
            PageSize.FIT_IMAGE -> {
                // The page takes the picture's shape; its longest side matches A4's.
                val scale = A4_LONG / max(imageWidth, imageHeight)
                (imageWidth * scale + 2 * margin) to (imageHeight * scale + 2 * margin)
            }
        }
        val scale = min((pageWidth - 2 * margin) / imageWidth, (pageHeight - 2 * margin) / imageHeight)
        val width = imageWidth * scale
        val height = imageHeight * scale
        return Placement(
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            x = (pageWidth - width) / 2,
            y = (pageHeight - height) / 2,
            width = width,
            height = height,
        )
    }
}
