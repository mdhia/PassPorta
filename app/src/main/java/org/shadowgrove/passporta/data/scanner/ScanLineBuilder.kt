package org.shadowgrove.passporta.data.scanner

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Four corners of a recognized text in its own reading direction: top left, top right, bottom
 * right, bottom left - each as x and y.
 */
class RawQuad(private val points: FloatArray) {

    init {
        require(points.size == 8) { "a quad has four corners" }
    }

    fun x(corner: Int): Float = points[corner * 2]
    fun y(corner: Int): Float = points[corner * 2 + 1]

    /** Reading direction in radians; 0 = left to right. */
    val angle: Float get() = atan2(y(1) - y(0), x(1) - x(0))
    val width: Float get() = hypot(x(1) - x(0), y(1) - y(0))
    val height: Float get() = hypot(x(3) - x(0), y(3) - y(0))

    companion object {
        /** An upright rectangle. */
        fun of(left: Float, top: Float, right: Float, bottom: Float) =
            RawQuad(floatArrayOf(left, top, right, top, right, bottom, left, bottom))
    }
}

class RawWord(val text: String, val quad: RawQuad)

/** A line as the recognizer delivers it. */
class RawLine(val quad: RawQuad, val words: List<RawWord>)

/**
 * Turns the recognizer's raw lines into lines the heuristics can work with.
 *
 * Deliberately without Android dependencies, so it can be verified in JVM unit tests. Three
 * weaknesses of the recognizer are repaired here:
 *
 * - **Tilted and sideways images.** The recognizer reads rotated text, but reports it in image
 *   coordinates: for a photo lying on its side, "height" would be the length of the line. All
 *   lines are therefore rotated into the common reading direction first.
 * - **Spaces inside numbers.** Numbers like "2038-458 -93128" are split although there is no
 *   real gap. The distance between the parts decides.
 * - **Torn lines.** On photos taken at an angle, one printed line often arrives as two.
 */
object ScanLineBuilder {

    fun build(lines: List<RawLine>): List<ScannedLine> {
        val usable = lines.filter { line -> line.words.any { it.text.isNotBlank() } }
        if (usable.isEmpty()) return emptyList()

        val angle = dominantAngle(usable)
        val cos = cos(angle)
        val sin = sin(angle)
        val placed = usable.map { line ->
            val xs = (0..3).map { line.quad.x(it) * cos + line.quad.y(it) * sin }
            val ys = (0..3).map { -line.quad.x(it) * sin + line.quad.y(it) * cos }
            Placed(
                text = joinWords(line),
                left = xs.min(),
                right = xs.max(),
                centerY = ys.average().toFloat(),
                height = line.quad.height,
                tilt = abs(angleDifference(line.quad.angle, angle)),
            )
        }

        // Text running across the main direction (e.g. a note along the edge) stays available,
        // but must not get mixed into the rows of the actual document.
        val (straight, tilted) = placed.partition { it.tilt <= MAX_TILT }
        val ordered = readingOrder(mergeFragments(straight)) + tilted

        val originX = ordered.minOf { it.left }
        val originY = ordered.minOf { it.top }
        return ordered.map { line ->
            ScannedLine(
                text = line.text,
                height = line.height.roundToInt(),
                top = (line.top - originY).roundToInt(),
                left = (line.left - originX).roundToInt(),
                right = (line.right - originX).roundToInt(),
                bottom = (line.bottom - originY).roundToInt(),
            )
        }
    }

    private class Placed(
        val text: String,
        val left: Float,
        val right: Float,
        val centerY: Float,
        val height: Float,
        val tilt: Float,
    ) {
        val top: Float get() = centerY - height / 2
        val bottom: Float get() = centerY + height / 2
    }

    /**
     * The reading direction most of the text agrees on, weighted by line length.
     *
     * Not a plain average: a single note printed along the edge would otherwise pull the result
     * away from the actual direction.
     */
    private fun dominantAngle(lines: List<RawLine>): Float {
        fun near(reference: RawLine) = lines.filter {
            abs(angleDifference(it.quad.angle, reference.quad.angle)) <= ANGLE_TOLERANCE
        }

        val group = lines.map(::near).maxBy { members -> members.sumOf { it.quad.width.toDouble() } }
        return atan2(
            group.sumOf { sin(it.quad.angle) * it.quad.width.toDouble() },
            group.sumOf { cos(it.quad.angle) * it.quad.width.toDouble() },
        ).toFloat()
    }

    /** Difference of two angles, normalized to -π..π. */
    private fun angleDifference(a: Float, b: Float): Float {
        var difference = (a - b) % FULL_TURN
        if (difference > FULL_TURN / 2) difference -= FULL_TURN
        if (difference < -FULL_TURN / 2) difference += FULL_TURN
        return difference
    }

    /** Joins the words of a line - with a space only where there actually is a gap. */
    private fun joinWords(line: RawLine): String {
        val cos = cos(line.quad.angle)
        val sin = sin(line.quad.angle)

        class Span(val text: String, val start: Float, val end: Float)

        val spans = line.words
            .filter { it.text.isNotBlank() }
            .map { word ->
                val along = (0..3).map { word.quad.x(it) * cos + word.quad.y(it) * sin }
                Span(word.text.trim(), along.min(), along.max())
            }
        val characters = spans.sumOf { it.text.length }
        val characterWidth = spans.sumOf { (it.end - it.start).toDouble() }.toFloat() / characters

        val text = StringBuilder()
        // The token grown so far - a "-" on its own says nothing, "1915-320-" does.
        var token = ""
        spans.forEachIndexed { index, span ->
            if (index > 0) {
                val gap = (span.start - spans[index - 1].end) / characterWidth
                if (characterWidth > 0 && belongsTogether(token, span.text, gap)) {
                    token += span.text
                } else {
                    text.append(' ')
                    token = span.text
                }
            } else {
                token = span.text
            }
            text.append(span.text)
        }
        return text.toString()
    }

    /**
     * "2038-458" + "-93128", "03.04." + "2026": a number that continues without a real gap.
     *
     * Deliberately only for numbers. Words are split the same way ("Österbe rg"), but measured
     * on real scans, genuine spaces between words are sometimes just as narrow - joining them
     * would do more harm than good.
     *
     * @param gap distance between the two parts in average character widths.
     */
    private fun belongsTogether(left: String, right: String, gap: Float): Boolean {
        val last = left.last()
        val first = right.first()
        return gap < NUMBER_GAP &&
            (last.isDigit() || last in NUMBER_SEPARATORS && left.any(Char::isDigit)) &&
            (first.isDigit() || first in NUMBER_SEPARATORS)
    }

    /** Reunites the pieces of a printed line that the recognizer has torn apart. */
    private fun mergeFragments(lines: List<Placed>): List<Placed> {
        val merged = mutableListOf<Placed>()
        lines.sortedBy { it.left }.forEach { line ->
            val index = merged.indexOfLast { continues(it, line) }
            if (index < 0) {
                merged += line
            } else {
                val start = merged[index]
                merged[index] = Placed(
                    text = "${start.text} ${line.text}",
                    left = start.left,
                    right = maxOf(start.right, line.right),
                    centerY = (start.centerY + line.centerY) / 2,
                    height = maxOf(start.height, line.height),
                    tilt = start.tilt,
                )
            }
        }
        return merged
    }

    /** Same row, same font size, and no more than a word gap apart - columns stay separate. */
    private fun continues(start: Placed, next: Placed): Boolean {
        val height = minOf(start.height, next.height)
        val gap = next.left - start.right
        return abs(start.centerY - next.centerY) <= height * ROW_TOLERANCE &&
            maxOf(start.height, next.height) <= height * MAX_HEIGHT_RATIO &&
            gap in -height * MAX_FRAGMENT_OVERLAP..height * MAX_FRAGMENT_GAP
    }

    /** Top to bottom; lines of one row from left to right. */
    private fun readingOrder(lines: List<Placed>): List<Placed> {
        val rows = mutableListOf<MutableList<Placed>>()
        lines.sortedBy { it.centerY }.forEach { line ->
            val row = rows.lastOrNull()
            val anchor = row?.first()
            if (anchor != null &&
                abs(line.centerY - anchor.centerY) <= maxOf(line.height, anchor.height) * ROW_TOLERANCE
            ) {
                row += line
            } else {
                rows += mutableListOf(line)
            }
        }
        return rows.flatMap { row -> row.sortedBy { it.left } }
    }

    private const val FULL_TURN = (2 * Math.PI).toFloat()

    /** Lines within this range share a reading direction (about 15 degrees). */
    private const val ANGLE_TOLERANCE = 0.26f

    /** Beyond this, a line runs across the document rather than along it (about 30 degrees). */
    private const val MAX_TILT = 0.52f

    private const val NUMBER_SEPARATORS = "-./:,"

    /**
     * In character widths. Measured: split numbers stay below 0.45, the narrow spaces between
     * the groups of a card number start at 0.6.
     */
    private const val NUMBER_GAP = 0.5f

    /** In line heights. */
    private const val ROW_TOLERANCE = 0.5f
    private const val MAX_FRAGMENT_GAP = 1.0f
    private const val MAX_FRAGMENT_OVERLAP = 1.0f
    private const val MAX_HEIGHT_RATIO = 1.6f
}
