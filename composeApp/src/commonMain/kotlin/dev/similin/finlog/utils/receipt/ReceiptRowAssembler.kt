package dev.similin.finlog.utils.receipt

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** One run of text as the OCR engine saw it, positioned in image pixels with y growing downwards. */
data class TextFragment(
    val text: String,
    val centerX: Double,
    val centerY: Double,
    val width: Double,
    val height: Double,
    /** Clockwise tilt of the text's baseline. Zero for a perfectly straight photo. */
    val angleDegrees: Double = 0.0
)

/**
 * Rebuilds the printed rows of a receipt from loose OCR fragments.
 *
 * OCR engines group text by proximity, so "TOTAL" on the left edge and "1,248.00"
 * on the right edge come back as unrelated blocks. Everything [ReceiptParser] does
 * relies on a label and its amount sharing a line, so they are joined back here.
 */
object ReceiptRowAssembler {

    /** Wider than any gap OCR emits inside a fragment, so the parser can still tell columns apart. */
    const val COLUMN_SEPARATOR = "  "

    /** How far a fragment may sit from its row, as a share of the smaller text height. */
    private const val ROW_TOLERANCE = 0.55

    fun assemble(fragments: List<TextFragment>): List<String> {
        val usable = fragments.filter { it.text.isNotBlank() }
        if (usable.isEmpty()) return emptyList()

        val rows = mutableListOf<MutableList<TextFragment>>()
        for (fragment in straighten(usable).sortedBy { it.centerY }) {
            val row = rows
                .mapNotNull { row -> distanceToRow(fragment, row)?.let { row to it } }
                .minByOrNull { it.second }
                ?.first
            if (row != null) row += fragment else rows += mutableListOf(fragment)
        }

        return rows
            .sortedBy { row -> row.sumOf { it.centerY } / row.size }
            .map { row -> row.sortedBy { it.centerX }.joinToString(COLUMN_SEPARATOR) { it.text.trim() } }
    }

    /**
     * Rotates every centre by the photo's overall tilt. Across a full-width receipt
     * even a 3 degree tilt moves the amount column by more than a line of text.
     */
    private fun straighten(fragments: List<TextFragment>): List<TextFragment> {
        val radians = -dominantAngle(fragments) * PI / 180.0
        val cosine = cos(radians)
        val sine = sin(radians)
        return fragments.map {
            it.copy(
                centerX = it.centerX * cosine - it.centerY * sine,
                centerY = it.centerX * sine + it.centerY * cosine
            )
        }
    }

    /** Median weighted by width: long lines measure tilt far more accurately than short ones. */
    private fun dominantAngle(fragments: List<TextFragment>): Double {
        val sorted = fragments.sortedBy { it.angleDegrees }
        val half = sorted.sumOf { it.width } / 2
        var seen = 0.0
        for (fragment in sorted) {
            seen += fragment.width
            if (seen >= half) return fragment.angleDegrees
        }
        return sorted.last().angleDegrees
    }

    /**
     * Vertical distance to the row's nearest neighbour, or null if the fragment
     * doesn't belong. Comparing with the neighbour instead of the row's average
     * keeps rows together on curled paper.
     */
    private fun distanceToRow(fragment: TextFragment, row: List<TextFragment>): Double? {
        val overlaps = row.any {
            val shared = (it.width + fragment.width) / 2 - abs(it.centerX - fragment.centerX)
            shared > minOf(it.width, fragment.width) / 2
        }
        if (overlaps) return null

        val neighbour = row.minBy { abs(it.centerX - fragment.centerX) }
        val distance = abs(neighbour.centerY - fragment.centerY)
        return distance.takeIf { it <= ROW_TOLERANCE * minOf(neighbour.height, fragment.height) }
    }
}
