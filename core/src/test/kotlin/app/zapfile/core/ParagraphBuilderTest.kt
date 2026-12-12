package app.zapfile.core

import app.zapfile.core.pdftext.PageAssembler
import app.zapfile.core.pdftext.PageImage
import app.zapfile.core.pdftext.PageItem
import app.zapfile.core.pdftext.ParagraphBuilder
import app.zapfile.core.pdftext.TextLine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ParagraphBuilderTest {

    /** Lines 14 points apart, like normal 11-point text. */
    private fun body(vararg texts: String, startTop: Float = 100f, size: Float = 11f) =
        texts.mapIndexed { i, text -> TextLine(text, size, false, startTop + i * 14f, startTop + i * 14f + 11f) }

    private fun texts(lines: List<TextLine>) = ParagraphBuilder.build(lines).map { it.text }

    @Test
    fun `lines close together form one paragraph, even when justified lines look odd`() {
        val lines = body("This paragraph is set to \"justified\", so both edges", "line up neatly. This paragraph is set to", "\"justified\" as well.")
        assertEquals(listOf("This paragraph is set to \"justified\", so both edges line up neatly. This paragraph is set to \"justified\" as well."), texts(lines))
    }

    @Test
    fun `an empty gap starts a new paragraph`() {
        val lines = body("Dear Reader,") + body("This letter shows", "what it can do.", startTop = 130f)
        assertEquals(listOf("Dear Reader,", "This letter shows what it can do."), texts(lines))
    }

    @Test
    fun `a size change separates a title from the text under it`() {
        val title = TextLine("Sample Letter", 20f, true, 60f, 80f)
        val date = TextLine("17 November 2026", 11f, false, 84f, 95f)
        val result = ParagraphBuilder.build(listOf(title, date))
        assertEquals(listOf("Sample Letter", "17 November 2026"), result.map { it.text })
        assertEquals(20f, result[0].fontSize, 0.01f)
        assertTrue(result[0].bold)
    }

    @Test
    fun `every bullet and number is its own paragraph`() {
        val lines = body("A shopping list", "• Rice", "• Vegetables", "1. Open the app", "2) Pick a file", "a. first", "- dash item")
        assertEquals(7, texts(lines).size)
    }

    @Test
    fun `hyphenated words are joined back`() {
        assertEquals(listOf("A smooth conversion."), texts(body("A smooth conver-", "sion.")))
        // A dash before a capital letter is kept: it is probably a real dash.
        assertEquals(listOf("Delhi- Mumbai"), texts(body("Delhi-", "Mumbai")))
    }

    @Test
    fun `pictures land between the right paragraphs`() {
        val paragraphs = ParagraphBuilder.build(body("Intro text") + body("After the picture", startTop = 400f))
        assertEquals(100f, paragraphs[0].top, 0.01f)
        val picture = PageImage(ByteArray(1), 200f, 150f, top = 200f)
        val order = PageAssembler.order(paragraphs, listOf(picture))
        assertEquals("Intro text", (order[0] as PageItem.Paragraph).paragraph.text)
        assertTrue(order[1] is PageItem.Picture)
        assertEquals("After the picture", (order[2] as PageItem.Paragraph).paragraph.text)
        // A picture above all the text comes first.
        val top = PageImage(ByteArray(1), 10f, 10f, top = 5f)
        assertTrue(PageAssembler.order(paragraphs, listOf(top)).first() is PageItem.Picture)
    }

    @Test
    fun `wide pictures are shrunk to the text width, keeping their shape`() {
        assertEquals(451f to 225.5f, PageAssembler.fitToWidth(902f, 451f, 451f))
        assertEquals(100f to 50f, PageAssembler.fitToWidth(100f, 50f, 451f))
    }

    @Test
    fun `blank lines are ignored`() {
        assertEquals(listOf("One"), texts(body("One", "   ")))
        assertTrue(ParagraphBuilder.build(emptyList()).isEmpty())
    }
}
