package org.shadowgrove.passporta.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanLineBuilderTest {

    /** An upright line; every word is given with its left and right edge. */
    private fun line(top: Float, height: Float, vararg words: Triple<String, Float, Float>) = RawLine(
        quad = RawQuad.of(words.first().second, top, words.last().third, top + height),
        words = words.map { (text, left, right) -> RawWord(text, RawQuad.of(left, top, right, top + height)) },
    )

    private fun texts(vararg lines: RawLine) = ScanLineBuilder.build(lines.toList()).map { it.text }

    @Test
    fun `a number split without a real gap is joined again`() {
        // 13 px per character, 6 px between the parts.
        assertEquals(
            listOf("Ticketnummer: 2038-458-93128"),
            texts(line(0f, 20f, Triple("Ticketnummer:", 0f, 169f), Triple("2038-458", 190f, 294f), Triple("-93128", 300f, 378f))),
        )
    }

    @Test
    fun `the groups of a card number keep their spaces`() {
        // 13 px per character, 9 px between the groups.
        assertEquals(
            listOf("40021 555010203 42"),
            texts(line(0f, 20f, Triple("40021", 0f, 65f), Triple("555010203", 74f, 191f), Triple("42", 200f, 226f))),
        )
    }

    @Test
    fun `a value stays separate from its label even if it sits close`() {
        assertEquals(listOf("Wagen: 7"), texts(line(0f, 20f, Triple("Wagen:", 0f, 78f), Triple("7", 80f, 93f))))
    }

    @Test
    fun `words are never joined`() {
        assertEquals(listOf("Museum für"), texts(line(0f, 20f, Triple("Museum", 0f, 78f), Triple("für", 79f, 118f))))
    }

    @Test
    fun `pieces of a torn line are reunited`() {
        assertEquals(
            listOf("Süddeutsche Fernbus"),
            texts(
                line(2f, 40f, Triple("Fernbus", 300f, 480f)),
                line(0f, 40f, Triple("Süddeutsche", 0f, 280f)),
            ),
        )
    }

    @Test
    fun `columns stay separate and are read row by row`() {
        assertEquals(
            listOf("Name: Erika Beispiel", "Sitz: 14A", "Wagen: 7", "Gleis: 3"),
            texts(
                line(0f, 20f, Triple("Name: Erika Beispiel", 0f, 260f)),
                line(40f, 20f, Triple("Wagen: 7", 0f, 104f)),
                line(1f, 20f, Triple("Sitz: 14A", 600f, 717f)),
                line(41f, 20f, Triple("Gleis: 3", 600f, 704f)),
            ),
        )
    }

    @Test
    fun `a photo lying on its side is read in its own direction`() {
        // Text runs from top to bottom; the first printed line is the one furthest to the right.
        fun sideways(x: Float, height: Float, length: Float, text: String): RawLine {
            val quad = RawQuad(floatArrayOf(x + height, 0f, x + height, length, x, length, x, 0f))
            return RawLine(quad, listOf(RawWord(text, quad)))
        }

        val lines = ScanLineBuilder.build(
            listOf(
                sideways(x = 100f, height = 20f, length = 300f, text = "Name: Erika Beispiel"),
                sideways(x = 200f, height = 60f, length = 500f, text = "Fähre Norddeich"),
                sideways(x = 150f, height = 20f, length = 380f, text = "Ticketnummer: 2396-595"),
            ),
        )

        assertEquals(listOf("Fähre Norddeich", "Ticketnummer: 2396-595", "Name: Erika Beispiel"), lines.map { it.text })
        assertEquals(listOf(60, 20, 20), lines.map { it.height })
        assertEquals(0, lines.first().top)
        assertEquals(500, lines.first().right - lines.first().left)
    }

    @Test
    fun `a note across the main direction does not disturb the rows`() {
        val across = RawQuad(floatArrayOf(520f, 0f, 520f, 200f, 500f, 200f, 500f, 0f))
        val lines = texts(
            RawLine(across, listOf(RawWord("Abriss", across))),
            line(0f, 20f, Triple("Erste Zeile des Tickets", 0f, 300f)),
            line(40f, 20f, Triple("Zweite Zeile des Tickets", 0f, 310f)),
        )
        assertEquals(listOf("Erste Zeile des Tickets", "Zweite Zeile des Tickets", "Abriss"), lines)
    }

    @Test
    fun `empty input yields no lines`() {
        assertTrue(ScanLineBuilder.build(emptyList()).isEmpty())
        assertTrue(texts(line(0f, 20f, Triple(" ", 0f, 10f))).isEmpty())
    }
}
