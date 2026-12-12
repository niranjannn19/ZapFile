package app.zapfile.convert

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Path
import android.graphics.PointF
import android.util.Log
import app.zapfile.core.options.ImageMath
import app.zapfile.core.options.PixelSize
import app.zapfile.core.pdftext.PageImage
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.util.IdentityHashMap
import kotlin.math.abs

/**
 * Finds the pictures drawn on one PDF page, with where they sit and how big they are on the page.
 * PdfBox walks through the page's drawing commands; we only listen for "draw a picture".
 */
class PdfImageFinder(private val pdfPage: PDPage) : PDFGraphicsStreamEngine(pdfPage) {

    private val found = mutableListOf<PageImage>()
    private val seen = IdentityHashMap<Any, Boolean>() // the same picture drawn twice on a page is kept once
    private val box = pdfPage.cropBox

    fun find(): List<PageImage> {
        processPage(pdfPage)
        return found
    }

    override fun drawImage(image: PDImage) {
        // The "current transformation matrix" says where the picture goes: it stretches a 1 x 1 square.
        val matrix = graphicsState.currentTransformationMatrix
        val width = abs(matrix.scalingFactorX)
        val height = abs(matrix.scalingFactorY)
        if (image.width < MIN_PIXELS || image.height < MIN_PIXELS || width < 12f || height < 12f) return // icons, lines, dots
        val key: Any = (image as? PDImageXObject)?.cosObject ?: image
        if (seen.put(key, true) != null) return

        val bytes = try {
            encode(image)
        } catch (e: Exception) {
            Log.w("ZapFile", "Skipped a picture in the PDF", e)
            null
        } catch (e: OutOfMemoryError) {
            null
        } ?: return
        // PDF measures from the bottom of the page; we measure from the top, like the text.
        val bottom = matrix.translateY - box.lowerLeftY
        val top = box.height - (bottom + height)
        found += PageImage(bytes, width, height, top)
    }

    /** Turns the picture into a JPG or PNG file. JPG pictures are copied as they are when possible. */
    private fun encode(image: PDImage): ByteArray? {
        val colours = runCatching { image.colorSpace.numberOfComponents }.getOrDefault(0)
        val masked = (image as? PDImageXObject)?.cosObject?.let { it.containsKey(COSName.SMASK) || it.containsKey(COSName.MASK) } == true
        val jpeg = image.suffix == "jpg" && colours != 4 && !image.isStencil // 4 colours = CMYK print colours
        if (jpeg && !masked && image.width <= MAX_SIDE && image.height <= MAX_SIDE) {
            // Keep the original JPG bytes: no quality loss at all.
            return image.createInputStream(listOf(COSName.DCT_DECODE.name)).use { it.readBytes() }
        }
        val bitmap: Bitmap = when {
            jpeg && !masked -> {
                val options = BitmapFactory.Options().apply {
                    inSampleSize = ImageMath.sampleSizeForLongestSide(image.width, image.height, MAX_SIDE)
                }
                image.createInputStream(listOf(COSName.DCT_DECODE.name)).use { BitmapFactory.decodeStream(it, null, options) }
            }
            // Other pictures are read whole by PdfBox (which also applies see-through masks), so skip huge ones.
            image.width.toLong() * image.height <= BitmapLoader.pixelBudget() -> image.image
            else -> null
        } ?: return null
        val fitted = BitmapLoader.scaleTo(bitmap, ImageMath.fitWithin(PixelSize(bitmap.width, bitmap.height), MAX_SIDE))
        return try {
            ByteArrayOutputStream().use { out ->
                if (fitted.hasAlpha()) fitted.compress(Bitmap.CompressFormat.PNG, 100, out)
                else fitted.compress(Bitmap.CompressFormat.JPEG, 85, out)
                out.toByteArray()
            }
        } finally {
            fitted.recycle()
        }
    }

    // Shapes and lines are not pictures: these drawing commands are ignored.
    override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) = Unit
    override fun clip(windingRule: Path.FillType) = Unit
    override fun moveTo(x: Float, y: Float) = Unit
    override fun lineTo(x: Float, y: Float) = Unit
    override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Unit
    override fun getCurrentPoint(): PointF = PointF(0f, 0f)
    override fun closePath() = Unit
    override fun endPath() = Unit
    override fun strokePath() = Unit
    override fun fillPath(windingRule: Path.FillType) = Unit
    override fun fillAndStrokePath(windingRule: Path.FillType) = Unit
    override fun shadingFill(shadingName: COSName) = Unit

    private companion object {
        const val MIN_PIXELS = 24
        const val MAX_SIDE = 2000
    }
}
