package dev.similin.finlog.utils.receipt

import dev.similin.finlog.data.models.DefaultPaymentMethods
import dev.similin.finlog.data.models.Money
import dev.similin.finlog.data.models.ParsedLineItem
import dev.similin.finlog.data.models.ParsedReceipt
import dev.similin.finlog.data.models.ReceiptField
import dev.similin.finlog.data.models.RecognizedText
import kotlin.math.abs

/**
 * Turns OCR output into a structured, editable guess at what the receipt says.
 * Deliberately defensive: receipts vary wildly in layout, so every rule here is
 * a heuristic over plain text rather than a fixed template, and a field that
 * can't be found honestly comes back null instead of a fabricated value.
 */
object ReceiptParser {

    /** Labels that only ever mean the final amount, most specific first. */
    private val finalTotalLabels = words(
        "grand total", "net total", "total payable", "amount payable", "net payable", "total due",
        "amount due", "balance due", "total amount", "net amount", "bill amount"
    )
    private val totalLabel = word("total")
    private val subtotalLabels = words("subtotal", "sub total", "sub-total")
    private val notTheTotal = Regex(
        """sub\s*-?\s*total|total\s*(?:no\b|items?|qty|quantity|pcs|savings?|saved|discount|tax|gst|cgst|sgst|igst|vat)|taxable|tender"""
    )

    private val taxTotalLabels = words("total tax", "total gst", "total vat", "tax total", "tax amount")
    /** Printed as separate rows that have to be added together. */
    private val taxComponentLabels = words("cgst", "sgst", "utgst", "igst", "cess")
    private val taxLabels = words("gst", "vat", "tax")
    private val notTheTax = Regex(
        """gstin|taxable|tax\s*invoice|(?:gst|vat|tax)\s*(?:no|id|reg|number)\b|before\s*tax|incl"""
    )

    private val discountLabels = words("total discount", "discount", "you saved", "less disc")

    private val receiptNumberPattern = Regex(
        """\b(?:receipt|invoice|inv|bill|order|ref)\s*(?:number|num|no|#)[\s.:#\-]*([a-z0-9][a-z0-9/\-]*)""",
        RegexOption.IGNORE_CASE
    )

    private val genericHeading = Regex(
        """\W*(?:(?:retail|tax|gst|cash|sales?|original|duplicate|customer|copy|invoice|receipt|bill|memo|welcome|to|thank|you)\W*)+""",
        RegexOption.IGNORE_CASE
    )
    private val notAMerchant = Regex("""gstin|fssai|\bphone\b|\btel\b|\bmob(?:ile)?\b|www\.|https?:|@""")

    private val notAnItem = Regex(
        """\b(?:table|token|phone|ph|tel|mob|mobile|pin|pincode|fssai|gstin|cashier|date|time|covers|pax|counter|pos|terminal|round\s*-?\s*off)\b"""
    )
    private val columnHeading = word("item|items|qty|quantity|rate|price|mrp|amount|amt|total|description|particulars|hsn")
    private val serialPrefix = Regex("""^\d{1,3}[.)]\s*(?=\D)""")
    private val quantityPrefix = Regex("""^(\d+(?:\.\d+)?)\s*[xX×*]\s*(.+)$""")
    private val betweenNumbers = Regex("""[\sxX×*@=|]*""")

    fun parse(recognized: RecognizedText, currencyCode: String): ParsedReceipt {
        val lines = recognized.lines.map { it.trim() }.filter { it.isNotEmpty() }
        val receipt = Lines(lines, lines.map(::normalizeForLabels), currencyCode)

        val merchant = findMerchant(receipt)
        val date = ReceiptDateExtractor.findFirst(lines)

        val total = findTotal(receipt)
        val subtotal = receipt.firstAmount(subtotalLabels)
        val tax = findTax(receipt)
        val discount = receipt.firstAmount(discountLabels)

        val uncertain = mutableSetOf<ReceiptField>()
        if (merchant == null) uncertain += ReceiptField.MERCHANT
        if (date == null) uncertain += ReceiptField.DATE
        if (total == null) uncertain += ReceiptField.TOTAL

        val reconciles = reconciles(total, subtotal, tax, discount)
        if (reconciles == false) {
            uncertain += ReceiptField.TOTAL
            uncertain += ReceiptField.SUBTOTAL
        }

        return ParsedReceipt(
            merchant = merchant,
            date = date,
            total = total,
            subtotal = subtotal,
            tax = tax,
            discount = discount,
            receiptNumber = findReceiptNumber(lines),
            paymentMethodGuess = findPaymentMethod(receipt.labels),
            lineItems = findLineItems(receipt),
            uncertainFields = uncertain,
            hasValidationWarning = total == null || reconciles == false
        )
    }

    /** The receipt's text next to a lowercase copy that is only used for matching labels. */
    private class Lines(val text: List<String>, val labels: List<String>, val currencyCode: String) {

        /** The amount on this line, or alone on the next one when OCR split the row. */
        fun amountAt(index: Int): Money? {
            MoneyTextExtractor.lastAmountOn(text[index], currencyCode)?.let { return it }
            val next = text.getOrNull(index + 1) ?: return null
            if (MoneyTextExtractor.clean(next).any(Char::isLetter)) return null
            return MoneyTextExtractor.lastAmountOn(next, currencyCode)
        }

        fun amounts(label: Regex, exclude: Regex? = null): List<Money> = labels.indices
            .filter { label.containsMatchIn(labels[it]) && exclude?.containsMatchIn(labels[it]) != true }
            .mapNotNull(::amountAt)

        fun firstAmount(priority: List<Regex>, exclude: Regex? = null): Money? =
            priority.firstNotNullOfOrNull { amounts(it, exclude).firstOrNull() }
    }

    private fun word(text: String) = Regex("""(?<![a-z])(?:$text)(?![a-z])""")

    private fun words(vararg texts: String) = texts.map { word(it) }

    /** Lowercases and repairs the misreads that would hide a label, like "T0TAL" or "TOTA1". */
    private fun normalizeForLabels(line: String): String = line.lowercase()
        .replace(Regex("""(?<=[a-z])0(?=[a-z])"""), "o")
        .replace(Regex("""\btota[1i|]"""), "total")
        .replace(Regex("""\s+"""), " ")

    /**
     * The first text that reads like a name rather than a heading, a date or a
     * code - receipts almost always lead with the merchant name.
     */
    private fun findMerchant(receipt: Lines): String? = receipt.text
        .flatMap { it.split(ReceiptRowAssembler.COLUMN_SEPARATOR) }
        .map { it.trim() }
        .firstOrNull { text ->
            val letters = text.count { it.isLetter() }
            letters >= 3 &&
                letters * 2 >= text.count { !it.isWhitespace() } &&
                !genericHeading.matches(text) &&
                !notAMerchant.containsMatchIn(text.lowercase()) &&
                findReceiptNumber(listOf(text)) == null &&
                ReceiptDateExtractor.findFirst(listOf(text)) == null
        }

    /** A bare "total" can also head a running or pre-tax sum, so the largest one is taken. */
    private fun findTotal(receipt: Lines): Money? =
        receipt.firstAmount(finalTotalLabels, exclude = notTheTotal)
            ?: receipt.amounts(totalLabel, exclude = notTheTotal).maxOrNull()

    private fun findTax(receipt: Lines): Money? {
        receipt.firstAmount(taxTotalLabels, exclude = notTheTax)?.let { return it }
        val components = taxComponentLabels.mapNotNull { receipt.amounts(it, exclude = notTheTax).firstOrNull() }
        if (components.isNotEmpty()) return components.reduce(Money::plus)
        return receipt.firstAmount(taxLabels, exclude = notTheTax)
    }

    private fun findReceiptNumber(lines: List<String>): String? = lines.firstNotNullOfOrNull { line ->
        receiptNumberPattern.findAll(line)
            .map { it.groupValues[1].trimEnd('-', '/') }
            .firstOrNull { number -> number.any(Char::isDigit) }
    }

    private fun findPaymentMethod(labels: List<String>): String? {
        val joined = labels.joinToString("\n")
        fun has(text: String) = word(text).containsMatchIn(joined)
        return when {
            has("upi|gpay|google pay|phonepe") -> "UPI"
            has("credit card") -> "Credit Card"
            has("debit card") -> "Debit Card"
            has("card") -> "Credit Card"
            has("cash(?! (?:memo|bill|receipt))") -> "Cash"
            else -> null
        }.takeIf { it in DefaultPaymentMethods.names }
    }

    private class ItemRow(val name: String, val numbers: List<NumberToken>)

    private fun findLineItems(receipt: Lines): List<ParsedLineItem> {
        val summaryLabels = subtotalLabels + finalTotalLabels + totalLabel
        val end = receipt.labels.indices.firstOrNull { index ->
            summaryLabels.any { it.containsMatchIn(receipt.labels[index]) } && receipt.amountAt(index) != null
        } ?: receipt.labels.size

        val rows = (0 until end).mapNotNull { readItemRow(receipt, it) }
        // Once any price has decimals they all do, which rules out house numbers and the like
        val pricesHaveDecimals = rows.any { it.numbers.last().hasDecimals }
        return rows
            .filter { !pricesHaveDecimals || it.numbers.last().hasDecimals }
            .map(::toLineItem)
    }

    private fun readItemRow(receipt: Lines, index: Int): ItemRow? {
        if (isNotAnItem(receipt, index)) return null
        val line = MoneyTextExtractor.clean(receipt.text[index])
        val numbers = trailingNumbers(line, receipt.currencyCode)
        val total = numbers.lastOrNull() ?: return null
        // A long undecorated integer is a phone number or a PIN code, not a price
        if (total.money == null || (!total.hasDecimals && total.value >= 100_000)) return null

        val name = line.substring(0, numbers.first().range.first).trim(' ', '-', ':', '|', '@', '.')
        if (name.count(Char::isLetter) >= 2) return ItemRow(name, numbers)

        // Supermarkets print the name on its own line, with "2 x 120.00  240.00" below it
        if (numbers.size < 2 || index == 0 || isNotAnItem(receipt, index - 1)) return null
        val previous = receipt.text[index - 1]
        if (columnHeading.findAll(receipt.labels[index - 1]).count() >= 2) return null
        if (previous.count(Char::isLetter) < 2) return null
        if (trailingNumbers(MoneyTextExtractor.clean(previous), receipt.currencyCode).isNotEmpty()) return null
        return ItemRow(previous, numbers)
    }

    private fun isNotAnItem(receipt: Lines, index: Int): Boolean {
        val label = receipt.labels[index]
        return notAnItem.containsMatchIn(label) ||
            (taxComponentLabels + taxLabels + discountLabels).any { it.containsMatchIn(label) } ||
            findReceiptNumber(listOf(receipt.text[index])) != null ||
            ReceiptDateExtractor.findFirst(listOf(receipt.text[index])) != null
    }

    /** The quantity, price and total columns: the unbroken run of numbers that ends the line. */
    private fun trailingNumbers(line: String, currencyCode: String): List<NumberToken> {
        val run = ArrayDeque<NumberToken>()
        var runStart = line.length
        for (token in MoneyTextExtractor.numbersOn(line, currencyCode).asReversed()) {
            val gap = line.substring(token.range.last + 1, runStart)
            // The last price may carry a tax code or the Indian "/-"
            val belongs = betweenNumbers.matches(gap) || (run.isEmpty() && gap.trim().length <= 2)
            if (!belongs) break
            run.addFirst(token)
            runStart = token.range.first
        }
        return run
    }

    private fun toLineItem(row: ItemRow): ParsedLineItem {
        val withoutSerial = row.name.replace(serialPrefix, "")
        val prefix = quantityPrefix.find(withoutSerial)
        val total = row.numbers.last()
        val others = row.numbers.dropLast(1)

        // Only trust quantity and price columns when they multiply out to the total
        val pair = others.indices.firstNotNullOfOrNull { i ->
            others.drop(i + 1)
                .firstOrNull { it.money != null && abs(others[i].value * it.value - total.value) < 0.02 }
                ?.let { others[i] to it }
        }
        return ParsedLineItem(
            name = (prefix?.groupValues?.get(2) ?: withoutSerial).trim(),
            quantity = pair?.first?.value ?: prefix?.groupValues?.get(1)?.toDoubleOrNull(),
            unitPrice = pair?.second?.money,
            total = total.money
        )
    }

    /** Null when there isn't enough data to check; true/false once there is. */
    private fun reconciles(total: Money?, subtotal: Money?, tax: Money?, discount: Money?): Boolean? {
        if (total == null || subtotal == null) return null
        val zero = Money.zero(subtotal.currencyCode)
        val taxIncluded = subtotal - (discount ?: zero)
        val taxAdded = taxIncluded + (tax ?: zero)
        val tolerance = maxOf(100L, total.minorUnits / 100L)
        return listOf(taxAdded, taxIncluded).any { abs(it.minorUnits - total.minorUnits) <= tolerance }
    }
}
