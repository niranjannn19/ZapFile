package app.zapfile.core

import app.zapfile.core.image.AiTiles
import app.zapfile.core.image.AreaResample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class AiTilesTest {

    /** Every pixel is kept by exactly one tile, and each kept part sits inside the model's square. */
    private fun checkPlan(width: Int, height: Int) {
        val tiles = AiTiles.plan(width, height)
        val covered = IntArray(width * height)
        for (t in tiles) {
            assertTrue(t.keepWidth > 0 && t.keepHeight > 0)
            assertTrue("offset x $t", t.offsetX >= 0 && t.offsetX + t.keepWidth <= AiTiles.MODEL_SIZE)
            assertTrue("offset y $t", t.offsetY >= 0 && t.offsetY + t.keepHeight <= AiTiles.MODEL_SIZE)
            if (width >= AiTiles.MODEL_SIZE) assertTrue(t.readX >= 0 && t.readX + AiTiles.MODEL_SIZE <= width)
            if (height >= AiTiles.MODEL_SIZE) assertTrue(t.readY >= 0 && t.readY + AiTiles.MODEL_SIZE <= height)
            for (y in t.keepY until t.keepY + t.keepHeight) for (x in t.keepX until t.keepX + t.keepWidth) covered[y * width + x]++
        }
        assertTrue("$width x $height", covered.all { it == 1 })
        assertEquals(AiTiles.count(width, height), tiles.size)
    }

    @Test
    fun `tiles cover every pixel exactly once`() {
        for ((w, h) in listOf(1 to 1, 50 to 30, 128 to 128, 129 to 300, 300 to 129, 1000 to 777, 96 to 97)) checkPlan(w, h)
    }

    @Test
    fun `tiles away from the edges see their neighbours`() {
        val inner = AiTiles.plan(1000, 1000).filter { it.keepX in 100..800 && it.keepY in 100..800 }
        assertTrue(inner.isNotEmpty())
        inner.forEach { assertEquals(AiTiles.PAD, it.offsetX); assertEquals(AiTiles.PAD, it.offsetY) }
    }

    @Test
    fun `clamp copies the nearest edge`() {
        assertEquals(0, AiTiles.clamp(-5, 10))
        assertEquals(9, AiTiles.clamp(12, 10))
        assertEquals(4, AiTiles.clamp(4, 10))
    }

    @Test
    fun `area shrink keeps flat colours and averages exactly`() {
        val flat = FloatArray(12 * 12 * 3) { 0.4f }
        for (target in listOf(6, 9)) {
            val out = AreaResample.shrink(flat, 12, 12, target, target, 3)
            assertTrue(out.all { abs(it - 0.4f) < 1e-5f })
        }
        // 2x2 blocks average to their mean.
        val src = floatArrayOf(0f, 1f, 2f, 3f, /* row 2 */ 4f, 5f, 6f, 7f)
        val half = AreaResample.shrink(src, 4, 2, 2, 1, 1)
        assertEquals(2.5f, half[0], 1e-5f)
        assertEquals(4.5f, half[1], 1e-5f)
    }

    @Test
    fun `four to three keeps the total brightness`() {
        val src = FloatArray(8 * 8) { (it % 7).toFloat() }
        val out = AreaResample.shrink(src, 8, 8, 6, 6, 1)
        val before = src.sum() / src.size
        val after = out.sum() / out.size
        assertEquals(before, after, 1e-4f)
        AreaResample.spans(8, 6).forEach { assertEquals(1f, it.sumOf { p -> p.second.toDouble() }.toFloat(), 1e-5f) }
    }
}
