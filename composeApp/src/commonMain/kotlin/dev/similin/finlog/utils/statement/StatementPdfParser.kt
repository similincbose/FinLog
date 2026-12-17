package dev.similin.finlog.utils.statement

import dev.similin.finlog.data.models.Money
import dev.similin.finlog.utils.receipt.ReceiptDateExtractor
import kotlinx.datetime.LocalDate
import kotlin.math.abs

/**
 * Turns the words of a statement PDF into rows, whatever bank printed it.
 *
 * Nothing here knows a bank's layout. A row is a line starting with a date, and
 * the running balance (bank) or the printed totals (card) then prove whether the
 * rows were understood, so a layout that isn't is reported instead of imported.
 */
object StatementPdfParser {

    private class Line(val words: List<StatementWord>) {
        val page = words.first().page
        val y = words.first().y
        val height = words.maxOf { it.height }
        val text = words.joinToString(" ") { it.text }
    }

    private enum class Mark { CREDIT, DEBIT }

    /** [value] is signed only when the statement printed a minus or brackets. */
    private class Amount(val value: Money, val mark: Mark?, val right: Double)

    /** A dated line and the lines that belong with it. */
    private class Block(val date: LocalDate, val description: String, val amounts: List<Amount>)

    private class BankRow(val date: LocalDate, val description: String, val options: List<Amount>, val balance: Money)

    private const val DATE =
        """\d{1,2}[/.\-]\d{1,2}[/.\-](?:\d{4}|\d{2})|\d{4}-\d{2}-\d{2}|\d{1,2}(?:st|nd|rd|th)?[ \-/]+[A-Za-z]{3,9}[ \-/,']+(?:\d{4}|\d{2})|[A-Za-z]{3,9} \d{1,2}, ?\d{4}"""
    private val rowStart = Regex("""^(?:\d{1,6}[.)]? +)?($DATE)(?!\d)""")
    /** A value date or a time can follow the transaction date. */
    private val afterDate = Regex("""^[ |,]*(?:(?:$DATE)(?!\d)|\d{1,2}:\d{2}(?::\d{2})?(?: ?[AaPp][Mm])?)""")
    private val money = Regex("""^([+\-(]?)(?:₹|Rs\.?|INR)?([+\-]?)(\d[\d,]*\.\d{2})\)?-?(CR|DR|C|D)?$""", RegexOption.IGNORE_CASE)

    private val opening = Regex("""opening bal|brought forward|\bb/f\b|balance b/?f""", RegexOption.IGNORE_CASE)
    private val closing = Regex("""closing bal|carried forward|\bc/f\b""", RegexOption.IGNORE_CASE)
    private val notARowPart = Regex(
        """^page\b|\bpage \d|page total|grand total|^\*|statement|opening bal|closing bal|brought forward|carried forward|computer generated|registered office|\btotal\b""",
        RegexOption.IGNORE_CASE
    )
    private val cardWords = Regex("""minimum amount due|total amount due|minimum payment|total dues|credit limit""", RegexOption.IGNORE_CASE)
    private val purchases = Regex("""purchase|debits?\b|new charges|spends""", RegexOption.IGNORE_CASE)
    private val payments = Regex("""payments?\b|credits?\b""", RegexOption.IGNORE_CASE)
    private val totalDue = Regex("""total (?:amount |payment )?dues?|closing bal""", RegexOption.IGNORE_CASE)
    private val previousDue = Regex("""previous|opening bal|last statement""", RegexOption.IGNORE_CASE)

    fun parse(words: List<StatementWord>, currencyCode: String): Statement {
        if (words.isEmpty()) {
            throw StatementException("This PDF has no text in it, so it's probably a scan or photo. Download the statement from your bank's app or website instead.")
        }
        val lines = assemble(words)
        val starts = lines.map { startOf(it) }

        val bank = readBank(lines, starts, currencyCode)
        if (bank != null && bank.second) return bank.first
        val card = readCard(lines, starts, currencyCode)
        if (card != null && (bank == null || lines.any { cardWords.containsMatchIn(it.text) })) return card
        return bank?.first ?: throw StatementException("No transactions found in this file. FinLog may not know this statement's layout.")
    }

    private fun assemble(words: List<StatementWord>): List<Line> {
        val lines = mutableListOf<MutableList<StatementWord>>()
        for (word in words.filter { it.text.isNotBlank() }.sortedWith(compareBy({ it.page }, { it.y }))) {
            val line = lines.lastOrNull()?.takeIf { it[0].page == word.page && abs(it[0].y - word.y) <= 0.5 * minOf(it[0].height, word.height) }
            if (line != null) line += word else lines += mutableListOf(word)
        }
        return lines.map { line -> Line(line.sortedBy { it.left }) }
    }

    /** The date a row begins with, and how much of the line's text dates take up. */
    private fun startOf(line: Line): Pair<LocalDate, Int>? {
        val match = rowStart.find(line.text) ?: return null
        val date = ReceiptDateExtractor.findFirst(listOf(match.groupValues[1])) ?: return null
        var end = match.range.last + 1
        repeat(2) { afterDate.find(line.text.substring(end))?.let { end += it.range.last + 1 } }
        return date to end
    }

    // region Blocks

    /**
     * Long descriptions wrap. Some banks wrap below the dated line, others centre
     * it, so wrapped lines go to whichever side of the widest gap they are on.
     */
    private fun blocks(lines: List<Line>, starts: List<Pair<LocalDate, Int>?>, needed: Int, currency: String): List<Block> {
        val startIndexes = starts.indices.filter { starts[it] != null }
        val above = mutableMapOf<Int, List<Line>>()
        val below = mutableMapOf<Int, List<Line>>()
        startIndexes.forEachIndexed { position, index ->
            val next = startIndexes.getOrNull(position + 1)
            val between = lines.subList(index + 1, next ?: lines.size)
            val samePage = between.takeWhile { it.page == lines[index].page && !notARowPart.containsMatchIn(it.text) }
            val reachesNext = next != null && samePage.size == between.size && lines[next].page == lines[index].page
            val chain = listOf(lines[index]) + samePage + if (reachesNext) listOf(lines[next]) else emptyList()
            val gaps = chain.zipWithNext { a, b -> b.y - a.y }
            if (reachesNext && gaps.size > 1 && gaps.max() > 1.15 * gaps.min()) {
                val split = gaps.indexOf(gaps.max())
                below[index] = samePage.take(split)
                above[next] = samePage.drop(split)
            } else {
                // Without a next row to bound it, only lines packed right below belong
                val packed = if (reachesNext) samePage.size else gaps.takeWhile { it <= 2.2 * lines[index].height }.size
                below[index] = samePage.take(minOf(packed, 5))
            }
        }
        return startIndexes.map { index ->
            val (date, end) = starts[index]!!
            val line = lines[index]
            var offset = 0
            val rest = line.words.filter { word -> (offset >= end).also { offset += word.text.length + 1 } }
            val amounts = amountsIn(rest, currency).toMutableList()
            val before = above[index].orEmpty()
            val after = below[index].orEmpty()
            for (other in after + before) if (amounts.size < needed) amounts += amountsIn(other.words, currency)
            val description = (before.map { it.words } + listOf(rest) + after.map { it.words })
                .joinToString(" ") { describe(it) }.replace(Regex(" +"), " ").trim()
            Block(date, description, amounts)
        }
    }

    private fun describe(words: List<StatementWord>): String {
        val lastAmount = words.indexOfLast { money.matches(it.text) }
        return words.filterIndexed { index, word ->
            val next = words.getOrNull(index + 1)
            val isMark = index > 0 && money.matches(words[index - 1].text) && markOf(word.text) != null
            // Some statements' fonts draw the rupee sign and small icons from letters, so "₹ 500.00 ●" reads "C 500.00 l"
            val isRupeeSign = word.text == "C" && next != null && money.matches(next.text) && next.left - word.right < 2 * word.height
            val isIcon = lastAmount in 0..<index && word.text.length == 1
            !money.matches(word.text) && !isMark && !isRupeeSign && !isIcon && word.text !in setOf("-", "+", "₹", "|")
        }.joinToString(" ") { it.text }
    }

    private fun markOf(text: String): Mark? = when (text.trim('.', '(', ')').uppercase()) {
        "CR", "C" -> Mark.CREDIT
        "DR", "D" -> Mark.DEBIT
        else -> null
    }

    private fun amountsIn(words: List<StatementWord>, currency: String): List<Amount> = words.mapIndexedNotNull { index, word ->
        val match = money.find(word.text) ?: return@mapIndexedNotNull null
        val (lead, inner, digits, suffix) = match.destructured
        val value = Money.fromInput(digits, currency) ?: return@mapIndexedNotNull null
        val isNegative = lead == "-" || lead == "(" || inner == "-" || word.text.endsWith("-")
        val before = words.take(index).takeLast(2).map { it.text }
        val hasPlus = lead == "+" || inner == "+" || before.lastOrNull() == "+" ||
            (before.firstOrNull() == "+" && before.last() in setOf("C", "₹", "Rs.", "Rs"))
        val mark = markOf(suffix) ?: words.getOrNull(index + 1)?.let { markOf(it.text) } ?: if (hasPlus) Mark.CREDIT else null
        Amount(if (isNegative) Money(-value.minorUnits, currency) else value, mark, word.right)
    }

    // endregion

    /** Amounts printed on a line matching [label] or the two lines under it, where tables put the values. */
    private fun near(label: Regex, lines: List<Line>, isRow: (Int) -> Boolean, currency: String): Set<Long> =
        lines.indices.filter { !isRow(it) && label.containsMatchIn(lines[it].text) }.flatMap { index ->
            (index..minOf(index + 2, lines.lastIndex)).filter { !isRow(it) && lines[it].page == lines[index].page }
                .flatMap { amountsIn(lines[it].words, currency) }
        }.map { signedBalance(it).minorUnits }.toSet()

    private fun signedBalance(amount: Amount): Money =
        if (amount.mark == Mark.DEBIT && !amount.value.isNegative) Money(-amount.value.minorUnits, amount.value.currencyCode) else amount.value

    // region Bank

    /** The statement, and whether its running balance shows it really is a bank statement. */
    private fun readBank(lines: List<Line>, starts: List<Pair<LocalDate, Int>?>, currency: String): Pair<Statement, Boolean>? {
        val openings = mutableSetOf<Long>()
        val closings = mutableSetOf<Long>()
        val read = mutableListOf<BankRow?>()
        for (block in blocks(lines, starts, needed = 2, currency)) {
            val balance = block.amounts.lastOrNull()?.let(::signedBalance)
            val options = block.amounts.dropLast(1).filter { !it.value.isZero }
            when {
                balance != null && opening.containsMatchIn(block.description) -> openings += balance.minorUnits
                balance != null && closing.containsMatchIn(block.description) -> closings += balance.minorUnits
                balance == null || options.isEmpty() -> read += null
                else -> read += BankRow(block.date, block.description, options, balance)
            }
        }
        // Dates before the first row and after the last are the statement's own, such as its period
        val first = read.indexOfFirst { it != null }
        if (first < 0) return null
        val body = read.subList(first, read.indexOfLast { it != null } + 1)
        val unread = body.count { it == null }

        fun links(rows: List<BankRow>) = rows.zipWithNext { a, b -> linked(a.balance, b) != null }
        val printed = body.filterNotNull()
        val rows = if (links(printed.reversed()).count { it } > links(printed).count { it }) printed.reversed() else printed

        val isRow = { index: Int -> starts[index] != null }
        openings += near(opening, lines, isRow, currency)
        closings += near(closing, lines, isRow, currency)

        val start = openings.map { Money(it, currency) }.firstOrNull { linked(it, rows[0]) != null }
        val amounts = rows.mapIndexed { index, row -> (if (index == 0) start else rows[index - 1].balance)?.let { linked(it, row) } }
        fun columnOf(isOut: Boolean) = amounts.filterNotNull().filter { (it.first == Direction.OUT) == isOut }.map { it.second.right }
        val outColumn = columnOf(true)
        val inColumn = columnOf(false)

        val result = rows.mapIndexed { index, row ->
            val amount = amounts[index]?.second ?: row.options.last()
            val direction = amounts[index]?.first ?: when (amount.mark) {
                Mark.CREDIT -> Direction.IN
                Mark.DEBIT -> Direction.OUT
                // Same column as rows whose direction the balance proved
                null -> {
                    val toOut = outColumn.minOfOrNull { abs(it - amount.right) } ?: Double.MAX_VALUE
                    val toIn = inColumn.minOfOrNull { abs(it - amount.right) } ?: Double.MAX_VALUE
                    when {
                        toOut < 8 && toIn > 8 -> Direction.OUT
                        toIn < 8 && toOut > 8 -> Direction.IN
                        else -> Direction.UNKNOWN
                    }
                }
            }
            StatementRow(row.date, row.description, amount.value.absolute(), direction, row.balance)
        }

        val broken = (1..rows.lastIndex).firstOrNull { amounts[it] == null }
        val isProven = rows.size > 1 || start != null
        val check = when {
            broken != null -> StatementCheck.Failed(
                "The balance stops adding up at ${describeRow(result[broken])}. A row there may be missing or misread."
            )
            unread > 0 -> StatementCheck.Failed("$unread dated ${if (unread == 1) "row" else "rows"} couldn't be read.")
            !isProven -> StatementCheck.Failed("There's only one transaction and no opening balance to check it against.")
            closings.isNotEmpty() && rows.last().balance.minorUnits !in closings ->
                StatementCheck.Failed("The last row's balance isn't the closing balance printed on the statement, so some rows may be missing.")
            else -> StatementCheck.Passed("Every balance adds up")
        }
        val linkCount = amounts.drop(1).count { it != null }
        val isBank = if (rows.size == 1) start != null else linkCount * 2 >= rows.size - 1
        return Statement(isCard = false, rows = result, check = check) to isBank
    }

    /** Which of the row's amounts takes [before] to its balance, and in which direction. */
    private fun linked(before: Money, row: BankRow): Pair<Direction, Amount>? {
        val change = row.balance - before
        val amount = row.options.firstOrNull { it.value.absolute() == change.absolute() } ?: return null
        return (if (change.isNegative) Direction.OUT else Direction.IN) to amount
    }

    // endregion

    private fun readCard(lines: List<Line>, starts: List<Pair<LocalDate, Int>?>, currency: String): Statement? {
        val rows = blocks(lines, starts, needed = 1, currency).mapNotNull { block ->
            // A due date next to an amount has no description; a transaction always does
            val amount = block.amounts.lastOrNull()?.takeIf { block.description.count(Char::isLetter) >= 3 } ?: return@mapNotNull null
            val isIn = amount.mark == Mark.CREDIT || amount.value.isNegative
            StatementRow(block.date, block.description, amount.value.absolute(), if (isIn) Direction.IN else Direction.OUT, null)
        }.filter { !it.amount.isZero }
        if (rows.isEmpty()) return null

        val spent = rows.filter { it.direction == Direction.OUT }.sumOf { it.amount.minorUnits }
        val paid = rows.filter { it.direction == Direction.IN }.sumOf { it.amount.minorUnits }
        val isRow = { index: Int -> starts[index] != null && lines[index].text.count(Char::isLetter) >= 5 }
        fun near(label: Regex) = near(label, lines, isRow, currency).map { abs(it) }.toSet()

        val before = near(previousDue)
        val due = near(totalDue)
        val fromDues = spent != paid && before.any { it + spent - paid in due }
        val fromTotals = spent > 0 && spent in near(purchases) && (paid == 0L || paid in near(payments))
        val check = if (fromDues || fromTotals) {
            StatementCheck.Passed("All rows add up to the statement's totals")
        } else {
            StatementCheck.Failed("The rows don't add up to totals printed on the statement, so one may be missing or misread.")
        }
        return Statement(isCard = true, rows = rows.sortedBy { it.date }, check = check)
    }

    private fun describeRow(row: StatementRow) = describeStatementRow(row)
}
