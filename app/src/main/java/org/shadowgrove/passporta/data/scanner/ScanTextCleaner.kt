package org.shadowgrove.passporta.data.scanner

/**
 * Corrects typical misreadings of the text recognition.
 *
 * Only corrections whose context is unambiguous: a wrongly "repaired" card number would be
 * worse than a visibly wrong one.
 */
object ScanTextCleaner {

    fun clean(text: String): String = text
        .trim()
        .replace(WHITESPACE, " ")
        .replace(SPLIT_TIME, "$1$2")
        .replace(SPLIT_DATE, "$1$2$3")
        .let(::restoreEszett)
        .replace(ZERO_BEFORE_WORD, "O")
        .split(' ')
        .joinToString(" ", transform = ::restoreDigits)

    /**
     * The Latin model has no "ß" in many fonts and delivers a capital "B": "StraBe", "WeiB".
     *
     * At the end of a word after a vowel that is unambiguous. Inside a word it is not ("LaBella"),
     * so only the common German stems are corrected there.
     */
    private fun restoreEszett(text: String): String = text
        .replace(ESZETT_AT_END, "ß")
        .replace(ESZETT_IN_STEM) { match -> match.value.dropLast(1) + "ß" }

    /**
     * "2O38-458-93128" -> "2038-458-93128": letters that look like digits, inside a token that
     * otherwise consists of digits. Short or mixed tokens like "O0" or "8Z80OBB" stay untouched -
     * there, the letter can be just as correct.
     */
    private fun restoreDigits(token: String): String {
        if (!DIGIT_LIKE_TOKEN.matches(token)) return token
        val digits = token.count(Char::isDigit)
        val lookalikes = token.count { it in ZERO_LIKE || it in ONE_LIKE }
        if (lookalikes == 0 || digits < MIN_DIGITS || digits < lookalikes * MIN_DIGIT_RATIO) return token

        return token.map { char ->
            when (char) {
                in ZERO_LIKE -> '0'
                in ONE_LIKE -> '1'
                else -> char
            }
        }.joinToString("")
    }

    private val WHITESPACE = Regex("""\s+""")

    /** "09: 36" and "03.04. 2026" - the recognizer likes to insert a space after the separator. */
    private val SPLIT_TIME = Regex("""(?<!\d)((?:[01]\d|2[0-3]):) ([0-5]\d)(?!\d)""")
    private val SPLIT_DATE = Regex("""(?<!\d)(\d{1,2}\.) ?(\d{1,2}\.) ?(\d{4}|\d{2})(?!\d)""")

    private val ESZETT_AT_END = Regex("""(?<=\p{L}[aeiouäöü])B(?![\p{L}\p{N}])""")

    /** "0liver": a zero directly in front of lowercase letters is the capital letter. */
    private val ZERO_BEFORE_WORD = Regex("""(?<![\p{L}\p{N}])0(?=\p{Ll}{2})""")

    /** The "B" itself must be a capital - "grob" and "Laub" are words of their own. */
    private val ESZETT_IN_STEM = Regex(
        """(?:(?i:stra)|(?<!\p{L})(?i:gro|grö|wei|hei|fu|fü|au|äu|schlie|flie|gie|gru|grü|sü|ma|spa|spä|blo|sto|stö|strau|sträu|flei|mei|drei|schie|genie))B(?=\p{Ll})""",
    )

    private val DIGIT_LIKE_TOKEN = Regex("""[\dOoIl|][\dOoIl|./:\-]*""")
    private const val ZERO_LIKE = "Oo"
    private const val ONE_LIKE = "Il|"
    private const val MIN_DIGITS = 4
    private const val MIN_DIGIT_RATIO = 3
}
