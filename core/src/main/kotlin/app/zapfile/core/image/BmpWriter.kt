package app.zapfile.core.image

import java.io.OutputStream

/**
 * Writes a plain 24-bit BMP picture. Android can read BMP but has no BMP writer, and the format is simple:
 * a small header, then the pixel rows from the bottom of the picture to the top, each padded to 4 bytes.
 *
 * Use: write the header once, then call [writeRow] for every row, starting with the BOTTOM row.
 */
class BmpWriter(private val width: Int, private val height: Int, private val out: OutputStream) {

    private val rowBytes = (width * 3 + 3) / 4 * 4 // each row is padded to a multiple of 4 bytes
    private val row = ByteArray(rowBytes)
    private var rowsWritten = 0

    init {
        require(width > 0 && height > 0) { "A picture needs a size" }
    }

    /** The total file size this picture will have. */
    val fileSize: Long get() = HEADER_SIZE + rowBytes.toLong() * height

    fun writeHeader() {
        val header = ByteArray(HEADER_SIZE)
        fun int(at: Int, value: Long) { for (i in 0 until 4) header[at + i] = (value shr (8 * i)).toByte() }
        fun short(at: Int, value: Int) { header[at] = value.toByte(); header[at + 1] = (value shr 8).toByte() }
        header[0] = 'B'.code.toByte()
        header[1] = 'M'.code.toByte()
        int(2, fileSize)
        int(10, HEADER_SIZE.toLong()) // where the pixels start
        int(14, 40) // size of the info header
        int(18, width.toLong())
        int(22, height.toLong()) // positive: rows go from bottom to top
        short(26, 1) // one colour plane
        short(28, 24) // 24 bits per pixel: blue, green, red
        int(34, rowBytes.toLong() * height)
        int(38, 2835) // 72 dots per inch, as dots per metre
        int(42, 2835)
        out.write(header)
    }

    /** Writes one row of pixels given as 0xAARRGGBB. See-through pixels are put on white. */
    fun writeRow(pixels: IntArray) {
        require(pixels.size >= width) { "Row is too short" }
        check(rowsWritten < height) { "All rows are already written" }
        for (x in 0 until width) {
            val pixel = pixels[x]
            val alpha = pixel ushr 24
            fun channel(shift: Int): Int {
                val value = (pixel shr shift) and 0xFF
                return (value * alpha + 255 * (255 - alpha)) / 255 // blend with white
            }
            row[x * 3] = channel(0).toByte() // blue
            row[x * 3 + 1] = channel(8).toByte() // green
            row[x * 3 + 2] = channel(16).toByte() // red
        }
        out.write(row)
        rowsWritten++
    }

    private companion object {
        const val HEADER_SIZE = 54
    }
}
