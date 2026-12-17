package dev.similin.finlog.utils.receipt

/**
 * Finds the number that identifies a receipt, whatever the shop calls it: "Bill
 * No: 1042", "Invoice # INV-7", "Txn ID 88213". Returns null rather than passing
 * off a date, a price or a phone number as one.
 */
object ReceiptNumberExtractor {

    /** Best identifier first. Letters that OCR confuses with digits accept either. */
    private val labelTiers = listOf(
        """rece[i1l]pt|rec[i1l]ept|rcpt|[i1l]nv[o0][i1l]ce|[i1l]nv|b[i1l]{3}|voucher|vch|memo""",
        """order|ticket|check|chk|document|doc|slip|folio|sales?""",
        """transaction|trans|txn|reference|ref|rrn|utr""",
        """kot|token"""
    )
    private const val QUALIFIER = """(?:(?:ref|serial|sl|s)\.?\s*)?(?:number|num|nbr|n[o0]|id|№)(?![a-z0-9])|#"""

    /** Either "bill no" in any punctuation, or the bare word when a colon follows: "Bill: 1042". */
    private val labels = labelTiers.map {
        Regex("""(?<![a-z0-9])(?:$it)\.?\s*(?:(?:$QUALIFIER)[\s.:#\-]*|:\s*)""", RegexOption.IGNORE_CASE)
    }

    /** "1042", "A-1042", "2026/INV/7", and a short prefix set apart by a space: "INV 1042". */
    private val value = Regex("""(?:[a-z]{1,4}\s?[\-/]?\s?)?[a-z0-9](?:[a-z0-9/\-]*[a-z0-9])?""", RegexOption.IGNORE_CASE)
    private val otherField = Regex("""\b(?:date|dt|time|tel|ph|mob|qty|rs|inr|tbl|amt|gst|pax)\b""", RegexOption.IGNORE_CASE)

    fun findIn(lines: List<String>): String? = labels.firstNotNullOfOrNull { label ->
        lines.indices.firstNotNullOfOrNull { findAt(lines, it, label) }
    }

    /** True when this line alone carries a labelled receipt number. */
    fun isOn(line: String): Boolean = findIn(listOf(line)) != null

    private fun findAt(lines: List<String>, index: Int, label: Regex): String? {
        val line = lines[index]
        for (match in label.findAll(line)) {
            valueAt(line, match.range.last + 1)?.let { return it }
            valueBelow(lines, index, match)?.let { return it }
        }
        return null
    }

    private fun valueAt(text: String, start: Int): String? {
        val match = value.matchAt(text, start) ?: return null
        val found = match.value
        val rest = text.substring(match.range.last + 1)
        val isPartOfSomethingElse =
            Regex("""^(?:[.,:]\d|%)""").containsMatchIn(rest) // a price or a time
        return found.takeIf {
            !isPartOfSomethingElse &&
                found.any(Char::isDigit) &&
                !otherField.containsMatchIn(found) &&
                ReceiptDateExtractor.findFirst(listOf(found)) == null
        }
    }

    /** For a heading row, "Bill No   Date", with the values printed in the same columns underneath. */
    private fun valueBelow(lines: List<String>, index: Int, label: MatchResult): String? {
        val below = lines.getOrNull(index + 1)?.split(ReceiptRowAssembler.COLUMN_SEPARATOR) ?: return null
        val line = lines[index]
        // Something other than a value follows the label in its own column, such as "Bill No & Date"
        val column = line.substring(0, label.range.first).split(ReceiptRowAssembler.COLUMN_SEPARATOR).size - 1
        val columns = line.split(ReceiptRowAssembler.COLUMN_SEPARATOR)
        if (columns.size != below.size) return null
        if (!columns[column].trim().endsWith(label.value.trim())) return null

        val text = below[column].trim()
        return valueAt(text, 0)?.takeIf { it.length == text.length }
    }
}
