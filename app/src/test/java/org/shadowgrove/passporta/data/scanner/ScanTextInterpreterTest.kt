package org.shadowgrove.passporta.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScanTextInterpreterTest {

    private fun line(text: String, left: Int, top: Int, height: Int = 20, width: Int = text.length * 12) =
        ScannedLine(text = text, height = height, top = top, left = left, right = left + width)

    @Test
    fun `labels and values of a two-column table are paired by row`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("Sommerfest am See", 0, 0, height = 40),
                line("Price:", 0, 100), line("€15,00", 300, 101),
                line("Zeitfenster:", 0, 140),
                line("Ticket Holder:", 0, 180), line("Erika Beispiel", 300, 180),
                line("Telephone Number:", 0, 220), line("030123456789", 300, 221),
                line("Ort:", 0, 260), line("Musterstadt", 300, 259),
            ),
            barcodeData = "ABC-not-a-number",
        )

        assertEquals("Sommerfest am See", result.title)
        assertEquals("Erika Beispiel", result.ownerName)
        assertEquals(
            listOf("Price" to "€15,00", "Telephone Number" to "030123456789", "Ort" to "Musterstadt"),
            result.fields.map { it.label to it.value },
        )
        // A phone number is not the number of the pass.
        assertNull(result.identifier)
    }

    @Test
    fun `a label above its value finds the number even if the code holds the same`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("Kartennummer:", 200, 0, height = 30),
                line("1234567890123456", 210, 50, height = 40),
                line("Barauszahlung ist nicht möglich.", 0, 300),
                line("Stoffladen", 0, 400, height = 60),
            ),
            barcodeData = "1234567890123456",
        )

        assertEquals("1234567890123456", result.identifier)
        assertEquals("Stoffladen", result.title)
        assertEquals(listOf("Kartennummer:", "Barauszahlung ist nicht möglich.", "Stoffladen"), result.textLines)
        assertEquals(emptyList<ScannedField>(), result.fields)
    }

    @Test
    fun `a label without a digit in its value does not become the number`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("Art des Tickets:", 0, 0), line("Einzelticket", 300, 0),
                line("Zeitfenster:", 0, 40),
            ),
            barcodeData = "55501020304",
        )
        // Falls through to the numeric barcode payload.
        assertEquals("55501020304", result.identifier)
    }

    @Test
    fun `short number labels count as whole words only`() {
        assertEquals(
            "9900112233445",
            ScanTextInterpreter.interpret(listOf(line("MARKT ID: 9900112233445", 0, 0))).identifier,
        )
        assertNull(ScanTextInterpreter.interpret(listOf(line("Gültig: ab 1. Mai", 0, 0))).identifier)
    }

    @Test
    fun `dates are not mistaken for the number`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("Veranstaltung 27.07. - 01.08.2027", 0, 0),
                line("40021 555010203 42", 0, 40),
            ),
        )
        assertEquals("40021 555010203 42", result.identifier)
    }

    @Test
    fun `the title loses trailing punctuation and is never a number or a label`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("4711 0815 4711", 0, 0, height = 50),
                line("Kundennummer:", 0, 60, height = 45),
                line("MARKT.", 400, 120, height = 40),
                line("Kleingedrucktes", 0, 500),
            ),
        )
        assertEquals("MARKT", result.title)
    }

    @Test
    fun `a slightly larger sentence does not beat a short line`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                line("Wir sparen dir ab jetzt den Papierbon!", 0, 0, height = 32),
                line("Supermarkt", 0, 40, height = 30),
                line("Kleingedrucktes", 0, 500),
            ),
        )
        assertEquals("Supermarkt", result.title)
    }

    @Test
    fun `a misread eszett no longer hides the name`() {
        val result = ScanTextInterpreter.interpret(listOf(line("Name: Erika WeiB", 0, 0)))
        assertEquals("Erika Weiß", result.ownerName)
    }

    @Test
    fun `without positions the next line is the value`() {
        val result = ScanTextInterpreter.interpret(
            listOf(
                ScannedLine("Konzerthaus", height = 40, top = 0),
                ScannedLine("Name", height = 20, top = 60),
                ScannedLine("Erika Beispiel", height = 20, top = 90),
                ScannedLine("Sitz:", height = 20, top = 120),
                ScannedLine("14A", height = 20, top = 150),
            ),
        )
        assertEquals("Erika Beispiel", result.ownerName)
        assertEquals(listOf(ScannedField("Sitz", "14A")), result.fields)
    }
}
