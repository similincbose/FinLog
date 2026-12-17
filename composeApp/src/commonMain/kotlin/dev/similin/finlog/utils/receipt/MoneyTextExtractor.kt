package dev.similin.finlog.utils.receipt

import dev.similin.finlog.data.models.Money

/** A standalone number on a receipt line. */
data class NumberToken(
    /** Null for numbers that can't be an amount, such as a weight of 0.500. */
    val money: Money?,
    val value: Double,
    val hasDecimals: Boolean,
    val range: IntRange
)

/** Pulls plausible money amounts out of OCR text - "Total: Rs. 1,248.00" -> Money. */
object MoneyTextExtractor {

    private val digitRun = Regex("""\d[\d.,]*""")

    private val plain = Regex("""\d+(?:\.\d{1,3}|,\d{2})?""")
    /** Covers both 1,248,000.00 and the Indian 12,48,000.00. */
    private val commaGrouped = Regex("""\d{1,3}(?:,\d{2,3})*,\d{3}(?:\.\d{1,2})?""")
    /** 1.248,00 - and 1.248.00, which is a comma OCR misread as a dot. */
    private val dotGrouped = Regex("""\d{1,3}(?:\.\d{3})+[.,]\d{2}""")

    private val currencyPrefix = Regex("""(?i)(?:\b(?:rs|inr|usd|eur|gbp|jpy|aed)\.?|[₹$€£¥])\s*(?=\d)""")
    /** The Latin model has no rupee sign and tends to return a stray letter in its place. */
    private val misreadSymbol = Regex("""(?<![A-Za-z0-9])[A-Za-z](?=\d[\d,]*\.\d{2}(?!\d))""")
    private val letterForZero = Regex("""(?<=\d[.,])[oO](?=[\doO])|(?<=[.,]\d)[oO](?![A-Za-z])|(?<=[.,][oO])[oO](?![A-Za-z])""")
    private val spaceAfterComma = Regex("""(?<=\d,)\s(?=\d{3}(?:\D|$))""")
    private val spaceInDecimals = Regex("""(?<=\d)(?:\s\.\s?|\.\s)(?=\d{2}\s*$)""")

    /** Undoes common OCR slips inside numbers. Run this before using [NumberToken.range]. */
    fun clean(line: String): String = line
        .replace(currencyPrefix, " ")
        .replace(misreadSymbol, " ")
        .replace(letterForZero, "0")
        .replace(spaceAfterComma, "")
        .replace(spaceInDecimals, ".")
        .trim()

    /**
     * The amount on a labelled line. Labels come before amounts, so the last one
     * wins, with "450.00" preferred over a bare count as in "450.00 (3 items)".
     */
    fun lastAmountOn(line: String, currencyCode: String): Money? {
        val amounts = numbersOn(clean(line), currencyCode).filter { it.money != null }
        return (amounts.lastOrNull { it.hasDecimals } ?: amounts.lastOrNull())?.money
    }

    /** Every standalone number on an already [clean]ed line, skipping dates, times, percentages and codes. */
    fun numbersOn(cleanLine: String, currencyCode: String): List<NumberToken> =
        digitRun.findAll(cleanLine).mapNotNull { match ->
            val raw = match.value.trimEnd('.', ',')
            val start = match.range.first
            val end = start + raw.length
            if (!isStandalone(cleanLine, start, end, '.' in raw)) return@mapNotNull null
            toToken(raw, start until end, currencyCode)
        }.toList()

    private fun isStandalone(line: String, start: Int, end: Int, hasDot: Boolean): Boolean {
        val before = line.getOrNull(start - 1)
        if (before != null) {
            if (before.isLetterOrDigit() || before == '/' || before == '#') return false
            // "Total:450" is fine, "10:45" and "98-76" are not
            if (before in ":-.," && line.getOrNull(start - 2)?.isDigit() == true) return false
        }

        val after = line.getOrNull(end) ?: return true
        val next = line.getOrNull(end + 1)
        return when {
            after == '%' || (after == ' ' && next == '%') -> false
            after in "/-:" -> next?.isLetterOrDigit() != true
            // Tills print a tax code right after the price: "3.99T"
            after.isLetter() -> hasDot && after.isUpperCase() && next?.isLetterOrDigit() != true
            else -> true
        }
    }

    private fun toToken(raw: String, range: IntRange, currencyCode: String): NumberToken? {
        val normalized = when {
            plain.matches(raw) -> raw.replace(',', '.')
            commaGrouped.matches(raw) -> raw.replace(",", "")
            dotGrouped.matches(raw) ->
                raw.dropLast(3).filter(Char::isDigit) + "." + raw.takeLast(2)
            else -> return null
        }
        return NumberToken(
            money = Money.fromInput(normalized, currencyCode),
            value = normalized.toDoubleOrNull() ?: return null,
            hasDecimals = '.' in normalized,
            range = range
        )
    }
}
