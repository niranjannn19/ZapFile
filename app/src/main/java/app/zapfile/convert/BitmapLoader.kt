package app.zapfile.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import app.zapfile.core.options.PixelSize
import java.io.IOException

/** Loads pictures safely: the right way up, and shrunk if needed so the phone never runs out of memory. */
object BitmapLoader {

    /** The most pixels we hold in memory at once. Smaller on phones with little memory. */
    fun pixelBudget(): Long {
        val perPicture = Runtime.getRuntime().maxMemory() / 4 / 4 // 4 bytes per pixel, room for 4 pictures
        return minOf(16_000_000L, perPicture).coerceAtLeast(2_000_000L)
    }

    /**
     * Loads the picture at [uri]. [sampleFor] gets the full width and height and returns
     * how much to shrink while loading (1 = full size, 2 = half, 4 = a quarter...).
     */
    fun load(context: Context, uri: Uri, sampleFor: (width: Int, height: Int) -> Int): Bitmap = try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) loadModern(context, uri, sampleFor) else loadOld(context, uri, sampleFor)
    } catch (e: OutOfMemoryError) {
        throw ConversionException(FailureReason.TOO_BIG, e)
    } catch (e: ConversionException) {
        throw e
    } catch (e: IOException) {
        throw ConversionException(FailureReason.UNREADABLE, e)
    } catch (e: SecurityException) {
        throw ConversionException(FailureReason.UNREADABLE, e)
    }

    /** Android 9+: ImageDecoder reads HEIC too, and turns photos the right way up by itself. */
    private fun loadModern(context: Context, uri: Uri, sampleFor: (Int, Int) -> Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetSampleSize(sampleFor(info.size.width, info.size.height).coerceAtLeast(1))
        }
    }

    /** Android 8: BitmapFactory, then we turn the photo ourselves using its EXIF rotation tag. */
    private fun loadOld(context: Context, uri: Uri, sampleFor: (Int, Int) -> Int): Bitmap {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw ConversionException(FailureReason.UNREADABLE)

        val options = BitmapFactory.Options().apply { inSampleSize = sampleFor(bounds.outWidth, bounds.outHeight).coerceAtLeast(1) }
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw ConversionException(FailureReason.UNREADABLE)

        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        return rotate(bitmap, orientation)
    }

    private fun rotate(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.postRotate(90f); matrix.postScale(-1f, 1f) }
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.postRotate(270f); matrix.postScale(-1f, 1f) }
            else -> return bitmap
        }
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** Changes the size of a picture. Returns the same picture if the size is already right. */
    fun scaleTo(bitmap: Bitmap, size: PixelSize): Bitmap {
        if (bitmap.width == size.width && bitmap.height == size.height) return bitmap
        val scaled = Bitmap.createScaledBitmap(bitmap, size.width, size.height, true)
        if (scaled !== bitmap) bitmap.recycle()
        return scaled
    }

    /** JPG cannot be see-through, so see-through areas are painted white first. */
    fun onWhite(bitmap: Bitmap): Bitmap {
        if (!bitmap.hasAlpha()) return bitmap
        val flat = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        Canvas(flat).apply {
            drawColor(Color.WHITE)
            drawBitmap(bitmap, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        }
        bitmap.recycle()
        return flat
    }
}
