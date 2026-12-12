package org.shadowgrove.passporta.data.scanner

import org.junit.Assert.assertEquals
import org.junit.Test

class ScanTextCleanerTest {

    private fun assertCleaned(expected: String, raw: String) = assertEquals(expected, ScanTextCleaner.clean(raw))

    private fun assertUntouched(text: String) = assertCleaned(text, text)

    @Test
    fun `capital B after a vowel at the end of a word becomes eszett`() {
        assertCleaned("Erika Weiß", "Erika WeiB")
        assertCleaned("Strauß,", "StrauB,")
    }

    @Test
    fun `capital B inside common German stems becomes eszett`() {
        assertCleaned("Bäckerstraße 12", "BäckerstraBe 12")
        assertCleaned("Großmann", "GroBmann")
        assertCleaned("außerhalb", "auBerhalb")
    }

    @Test
    fun `brand names and ordinary words keep their B`() {
        listOf("PayBack", "eBay", "LaBella", "grob", "Laub", "ABB", "Bob").forEach(::assertUntouched)
    }

    @Test
    fun `spaces after the separators of times and dates are removed`() {
        assertCleaned("Uhrzeit: 09:36", "Uhrzeit: 09: 36")
        assertCleaned("Datum: 03.04.2026", "Datum: 03.04. 2026")
        assertUntouched("Gleis 3: 12 Wagen")
    }

    @Test
    fun `letters inside a long number become digits`() {
        assertCleaned("Nr. 2038-458-93128", "Nr. 2O38-458-93l28")
    }

    @Test
    fun `short and mixed codes are left alone`() {
        listOf("O0", "Il", "8Z80OBB", "IO11", "Oslo").forEach(::assertUntouched)
    }

    @Test
    fun `a zero in front of lowercase letters is a capital O`() {
        assertCleaned("Oliver", "0liver")
        assertUntouched("0815")
        assertUntouched("A0k")
    }

    @Test
    fun `whitespace is normalized`() {
        assertCleaned("Sitz: 14A", "  Sitz:\t 14A ")
    }
}
