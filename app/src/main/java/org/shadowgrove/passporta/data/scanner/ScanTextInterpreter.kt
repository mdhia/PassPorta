package org.shadowgrove.passporta.data.scanner

import org.shadowgrove.passporta.data.local.entity.BarcodeType
import kotlin.math.abs

/**
 * A recognized text line, along with the geometry data relevant for the heuristic.
 *
 * All positions are pixels in the reading direction of the document - see [ScanLineBuilder].
 *
 * @param text recognized content.
 * @param height line height - serves as an approximation for the font size.
 * @param top distance from the top edge.
 * @param left distance from the left edge.
 * @param right right end of the line. Without horizontal extent ([left] = [right]), the
 *   heuristics fall back to the order of the lines.
 */
data class ScannedLine(
    val text: String,
    val height: Int,
    val top: Int,
    val left: Int = 0,
    val right: Int = left,
    val bottom: Int = top + height,
) {
    internal val hasExtent: Boolean get() = right > left
    internal val centerY: Float get() = (top + bottom) / 2f
}

/** An automatically recognized label-value pair, e.g. "Seat" / "14A". */
data class ScannedField(
    val label: String,
    val value: String,
)

/** A single barcode found on the scanned source. */
data class ScannedBarcode(
    val data: String,
    val type: BarcodeType,
    val ecc: String? = null,
) {

    /** Same visual code - decides deduplication regardless of minor format quirks. */
    override fun equals(other: Any?): Boolean =
        other is ScannedBarcode && data == other.data && type == other.type

    override fun hashCode(): Int = 31 * data.hashCode() + type.hashCode()
}

/** Pre-filled form values derived from an image or PDF. */
data class ScannedPass(
    val barcodeData: String? = null,
    val barcodeType: BarcodeType? = null,

    /**
     * Error correction level of the recognized code.
     *
     * Carried over so the redrawn barcode gets the same module grid as the scanned original.
     */
    val barcodeEcc: String? = null,

    /** All barcodes found on the source, deduplicated. Includes the primary code above. */
    val barcodes: List<ScannedBarcode> = emptyList(),

    val title: String? = null,
    val ownerName: String? = null,
    val identifier: String? = null,

    /** Automatically recognized additional fields in reading order. */
    val fields: List<ScannedField> = emptyList(),

    /** All recognized lines - serve as selection suggestions in the form. */
    val textLines: List<String> = emptyList(),

    /**
     * Set when the source itself could not be evaluated.
     *
     * Deliberately different from "nothing found": an empty camera file or a broken PDF
     * requires a different user reaction than an image without a barcode.
     */
    val sourceUnreadable: Boolean = false,
) {

    val hasBarcode: Boolean get() = !barcodeData.isNullOrBlank()
}

/**
 * Derives title, owner and card number from recognized text.
 *
 * Deliberately without Android dependencies, so the heuristics can be verified in JVM unit
 * tests. The results are suggestions - the user corrects them in the form.
 */
object ScanTextInterpreter {

    /** Two to three capitalized words, e.g. "Erika Mustermann". */
    private val NAME_PATTERN = Regex(
        """^\p{Lu}[\p{L}'\-]+(?:\s+\p{Lu}[\p{L}'\-]+){1,2}$""",
    )

    /** Names in uppercase with a slash, as on boarding passes: "MUSTERMANN/ERIKA". */
    private val AIRLINE_NAME_PATTERN = Regex("""^\p{Lu}[\p{L}\-]+/\p{Lu}[\p{L}\s\-]+$""")

    /** A digit sequence with optional separators. */
    private val NUMBER_PATTERN = Regex("""\d[\d\s./-]{4,}\d""")

    /** Dates and times - long digit sequences that are never a card number. */
    private val DATE_OR_TIME_PATTERN = Regex("""\d{1,2}\.\s?\d{1,2}\.(?:\s?\d{2,4})?|\d{1,2}:\d{2}""")

    private val NAME_LABELS = listOf("name", "inhaber", "passagier", "passenger", "kunde", "holder")

    private val NUMBER_LABELS = listOf(
        "nummer", "number", "nr.", "karte", "card", "konto", "account", "mitglied", "member",
        "ticket", "buchung", "booking", "referenz", "reference",
    )

    /** Short number labels that only count as a whole word: "EDEKA ID", "Order No.". */
    private val SHORT_NUMBER_LABEL = Regex("""\b(?:id|no)\b""", RegexOption.IGNORE_CASE)

    /** Labelled numbers that identify something other than the pass: phone, postcode, date. */
    private val OTHER_NUMBER_LABEL = Regex(
        """tel\.|telefon|phone|fax|mobil|handy|plz|postleitzahl|zip|hausn|house|steuer|iban|datum|date|uhr|zeit|time|preis|price|betrag""",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Lines with no letters or digits at all, e.g. divider lines like "---" or "***".
     *
     * Important: pure number lines must **not** be discarded - card numbers look exactly the
     * same.
     */
    private val NOISE_PATTERN = Regex("""^[^\p{L}\p{N}]+$""")

    /**
     * "Label: Value" in one line.
     *
     * Deliberately with numbered instead of named groups: named groups are only available in
     * `MatchResult` from API 26, but PassPorta supports API 24 and up.
     */
    private val LABEL_VALUE_PATTERN = Regex("""\s*([\p{L}][^:：]{0,29}?)\s*[:：]\s*(.+?)\s*""")

    /** "Label:" alone - the value is beside or below it. */
    private val LABEL_ONLY_PATTERN = Regex("""\s*([\p{L}][^:：]{0,29}?)\s*[:：]\s*""")

    private val TRAILING_PUNCTUATION = Regex("""[\s.,;:!]+$""")

    /** A recognized label with its value. */
    private class Labelled(val label: String, val value: String, val line: ScannedLine)

    /**
     * Rates how plausible the reading direction of a recognition pass is.
     *
     * Needed to determine the orientation of a photo. The mere character count is not enough
     * for this: text read sideways does yield many characters, but falls apart into isolated
     * fragments. Coherent words are the more reliable indicator, so they count extra.
     */
    fun orientationScore(lines: List<ScannedLine>): Int = lines.sumOf { line ->
        line.text.count(Char::isLetterOrDigit) + WORD_PATTERN.findAll(line.text).count() * WORD_BONUS
    }

    /**
     * @param lines recognized lines in reading order.
     * @param barcodeData barcode payload - filtered out of the text suggestions because it
     *   often appears as plain text below the code and doesn't make a meaningful title.
     */
    fun interpret(lines: List<ScannedLine>, barcodeData: String? = null): ScannedPass {
        val usable = lines
            .map { it.copy(text = ScanTextCleaner.clean(it.text)) }
            .filter { it.text.length in MIN_LINE_LENGTH..MAX_LINE_LENGTH }
            .filterNot { NOISE_PATTERN.matches(it.text) }

        // The printed payload stays in for the label search ("Kartennummer:" above the number
        // that is also in the code), but is neither a title nor a suggestion.
        val visible = usable.filterNot { it.text == barcodeData }
        val labelled = findLabelled(usable)

        val title = findTitle(visible, labelled)
        val ownerName = findName(usable, labelled, title)
        val identifier = findIdentifier(usable, labelled, barcodeData)

        return ScannedPass(
            title = title,
            ownerName = ownerName,
            identifier = identifier,
            fields = extractFields(
                labelled = labelled,
                // Anything already shown as title, name or number would just be a repeat in
                // the field list.
                exclude = setOfNotNull(title, ownerName, identifier, barcodeData),
            ),
            textLines = visible.map { it.text },
        )
    }

    /**
     * Finds label-value pairs in the recognized text.
     *
     * The notations common on tickets are recognized: "Seat: 14A" on one line, and "Seat:" with
     * the value beside it (tables) or below it. Deliberately no guessing without a colon -
     * treating every line as a potential label produces more noise than benefit.
     */
    private fun findLabelled(lines: List<ScannedLine>): List<Labelled> =
        lines.mapIndexedNotNull { index, line ->
            val (label, value) = parseLabelValue(line.text)
                ?: parseLabelOnly(line, index, lines)
                ?: return@mapIndexedNotNull null
            Labelled(label, value, line)
        }

    private fun extractFields(labelled: List<Labelled>, exclude: Set<String>): List<ScannedField> {
        val seenLabels = mutableSetOf<String>()
        return labelled
            .asSequence()
            .filterNot { it.value in exclude }
            .filter { seenLabels.add(it.label.lowercase()) }
            .take(MAX_FIELDS)
            .map { ScannedField(label = it.label, value = it.value) }
            .toList()
    }

    /** "Seat: 14A" - label and value on the same line. */
    private fun parseLabelValue(text: String): Pair<String, String>? {
        val match = LABEL_VALUE_PATTERN.matchEntire(text) ?: return null
        val label = match.groupValues[1].trim()
        val value = match.groupValues[2].trim()

        // "https://..." would otherwise pass as label "https" with value "//...".
        if (value.startsWith("//")) return null
        if (!isPlausibleLabel(label) || value.isEmpty()) return null
        return label to value
    }

    /** "Seat:" with the value beside or below it. */
    private fun parseLabelOnly(line: ScannedLine, index: Int, lines: List<ScannedLine>): Pair<String, String>? {
        val match = LABEL_ONLY_PATTERN.matchEntire(line.text) ?: return null
        val label = match.groupValues[1].trim()
        if (!isPlausibleLabel(label)) return null

        val value = valueLineFor(line, index, lines)?.text ?: return null
        // If the next label follows directly, the value doesn't belong to it.
        if (LABEL_ONLY_PATTERN.matches(value) || LABEL_VALUE_PATTERN.matches(value)) return null
        return label to value
    }

    /**
     * The line holding the value of a label that stands alone.
     *
     * First choice is the same row, to the right: tickets often set labels and values as a
     * two-column table, and sorted from top to bottom the next line would then be the next
     * label - or, worse, the value of a different label. Only then the line directly below.
     */
    private fun valueLineFor(label: ScannedLine, index: Int, lines: List<ScannedLine>): ScannedLine? {
        if (!label.hasExtent) return lines.getOrNull(index + 1)

        val others = lines.filter { it !== label && it.hasExtent }
        others
            .filter { it.left >= label.right - label.height / 2 }
            .filter { abs(it.centerY - label.centerY) <= maxOf(it.height, label.height) * ROW_TOLERANCE }
            .minByOrNull { it.left }
            ?.let { return it }

        return others
            .filter { it.centerY > label.bottom && it.top - label.bottom <= label.height * MAX_VALUE_DISTANCE }
            .filter { it.left < label.right && it.right > label.left }
            .minByOrNull { it.top }
    }

    /** A label contains letters and is not a pure number or time. */
    private fun isPlausibleLabel(label: String): Boolean =
        label.length in MIN_LABEL_LENGTH..MAX_LABEL_LENGTH && label.any(Char::isLetter)

    /**
     * Title = largest font in the upper part of the image. On tickets and cards, that's almost
     * always the issuer or the event.
     *
     * Numbers, labels ("Kartennummer:") and their values are never a title. Whole sentences
     * rarely are, even if they are set slightly larger - they only win against clearly smaller
     * text.
     */
    private fun findTitle(lines: List<ScannedLine>, labelled: List<Labelled>): String? {
        val taken = labelled.flatMap { listOf(it.line.text, it.value) }.toSet()
        val candidates = lines
            .filter { line -> line.text.count(Char::isLetter) > line.text.count(Char::isDigit) }
            .filterNot { it.text in taken || LABEL_ONLY_PATTERN.matches(it.text) }
        if (candidates.isEmpty()) return null

        val cutoff = lines.maxOf { it.top } * TITLE_SEARCH_FRACTION
        return candidates
            // A card whose upper part only holds the number still has a name further down.
            .run { filter { it.top <= cutoff }.ifEmpty { this } }
            .maxByOrNull { it.height * if (isSentence(it.text)) SENTENCE_PENALTY else 1f }
            ?.text
            ?.replace(TRAILING_PUNCTUATION, "")
            ?.takeIf { it.length >= MIN_LINE_LENGTH }
    }

    private fun isSentence(text: String): Boolean =
        text.count { it == ' ' } >= SENTENCE_WORDS - 1 || text.last() in ".!?"

    private fun findName(lines: List<ScannedLine>, labelled: List<Labelled>, title: String?): String? {
        // 1. Value of a label like "Name:" - in whichever of the layouts it was found.
        valueOf(lines, labelled, ::isNameLabel, ::isNameValue)?.let { return it }

        // 2. Boarding pass notation.
        lines.firstOrNull { AIRLINE_NAME_PATTERN.matches(it.text) }?.let { return it.text }

        // 3. Classic "first name last name". The title often looks exactly like that too.
        return lines.firstOrNull { it.text != title && NAME_PATTERN.matches(it.text) }?.text
    }

    private fun isNameLabel(label: String): Boolean {
        val lowercase = label.lowercase()
        return NAME_LABELS.any { lowercase.contains(it) } && !isNumberLabel(label)
    }

    private fun isNameValue(value: String): Boolean = value.count(Char::isLetter) >= 2 && value.none(Char::isDigit)

    private fun isNumberLabel(label: String): Boolean {
        val lowercase = label.lowercase()
        return (NUMBER_LABELS.any { lowercase.contains(it) } || SHORT_NUMBER_LABEL.containsMatchIn(label)) &&
            !OTHER_NUMBER_LABEL.containsMatchIn(label)
    }

    /**
     * 1. A labelled number ("Kartennummer", "Booking reference").
     * 2. The barcode payload if it is a plain number: on loyalty cards, the code simply holds
     *    the card number.
     * 3. Otherwise the longest digit sequence - card numbers are usually the longest number in
     *    the image.
     */
    private fun findIdentifier(lines: List<ScannedLine>, labelled: List<Labelled>, barcodeData: String?): String? {
        valueOf(lines, labelled, ::isNumberLabel) { it.any(Char::isDigit) }
            ?.let { value -> return NUMBER_PATTERN.find(value)?.value?.trim() ?: value }

        barcodeData?.takeIf { PLAIN_NUMBER.matches(it) }?.let { return it }

        val otherNumbers = labelled.filter { OTHER_NUMBER_LABEL.containsMatchIn(it.label) }.map { it.value }.toSet()
        return lines
            .asSequence()
            .filterNot { it.text in otherNumbers || OTHER_NUMBER_LABEL.containsMatchIn(it.text) }
            .flatMap { NUMBER_PATTERN.findAll(it.text.replace(DATE_OR_TIME_PATTERN, " ")) }
            .map { it.value.trim() }
            .filter { it != barcodeData && it.count(Char::isDigit) >= MIN_IDENTIFIER_DIGITS }
            .maxByOrNull { it.count(Char::isDigit) }
    }

    /**
     * First plausible value whose label satisfies [isLabel].
     *
     * Besides the pairs with a colon, a short line that only consists of the label counts as
     * well ("Name" above the name) - but only for this targeted search, not for the field list.
     */
    private fun valueOf(
        lines: List<ScannedLine>,
        labelled: List<Labelled>,
        isLabel: (String) -> Boolean,
        isValue: (String) -> Boolean,
    ): String? {
        labelled.firstOrNull { isLabel(it.label) && isValue(it.value) }?.let { return it.value }

        lines.forEachIndexed { index, line ->
            if (':' in line.text || line.text.length > MAX_LABEL_LENGTH || !isLabel(line.text)) return@forEachIndexed
            if (line.text.count { it == ' ' } >= MAX_BARE_LABEL_WORDS) return@forEachIndexed
            valueLineFor(line, index, lines)?.text
                ?.takeIf { !isLabel(it) && isValue(it) }
                ?.let { return it }
        }
        return null
    }

    private const val MIN_LINE_LENGTH = 2
    private const val MAX_LINE_LENGTH = 80

    /** Upper limit for automatically adopted fields - the rest would mostly be fine print. */
    private const val MAX_FIELDS = 10

    private const val MIN_LABEL_LENGTH = 2
    private const val MAX_LABEL_LENGTH = 30

    /** A label without a colon is at most this many words long. */
    private const val MAX_BARE_LABEL_WORDS = 3

    /** Only the upper third is searched for the title. */
    private const val TITLE_SEARCH_FRACTION = 0.35

    /** From this many words on, a line counts as a sentence. */
    private const val SENTENCE_WORDS = 6

    /** A sentence has to be set this much larger than a short line to still become the title. */
    private const val SENTENCE_PENALTY = 0.7f

    /** In line heights: how far beside the row center, and how far below, a value may sit. */
    private const val ROW_TOLERANCE = 0.6f
    private const val MAX_VALUE_DISTANCE = 2.5f

    private val PLAIN_NUMBER = Regex("""\d{6,24}""")
    private const val MIN_IDENTIFIER_DIGITS = 6

    /** A coherent word - three letters are enough as proof of actual legibility. */
    private val WORD_PATTERN = Regex("""\p{L}{3,}""")

    /** Weight of a recognized word compared to a single character. */
    private const val WORD_BONUS = 5
}
