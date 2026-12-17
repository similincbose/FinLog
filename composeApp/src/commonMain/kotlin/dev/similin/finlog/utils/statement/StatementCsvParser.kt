package dev.similin.finlog.utils.statement

import dev.similin.finlog.data.models.Money
import dev.similin.finlog.utils.date.asDayMonthYear
import dev.similin.finlog.utils.money.MoneyFormatter
import dev.similin.finlog.utils.receipt.ReceiptDateExtractor

internal fun describeStatementRow(row: StatementRow): String =
    "${row.date.asDayMonthYear()}, ${MoneyFormatter.format(row.amount)}"

/** Reads a CSV statement by the names of its columns. */
object StatementCsvParser {

    private val dateName = Regex("""date""")
    private val typeName = Regex("""dr\s*/\s*cr|cr\s*/\s*dr|debit\s*/\s*credit|^type$|transaction type|txn type""")
    private val outName = Regex("""withdrawal|debit|\bdr\b|paid out|money out""")
    private val inName = Regex("""deposit|credit|\bcr\b|paid in|money in""")
    private val amountName = Regex("""amount|\bamt\b""")
    private val balanceName = Regex("""balance""")
    private val descriptionName = Regex("""narration|description|particulars|details|remarks|merchant|payee""")

    private class Columns(val date: Int, val description: Int?, val out: Int?, val into: Int?, val amount: Int?, val type: Int?, val balance: Int?)

    fun parse(text: String, currencyCode: String): Statement {
        val rows = cells(text.removePrefix("﻿"))
        val headerIndex = rows.indexOfFirst { columnsOf(it) != null }
        if (headerIndex < 0) throw StatementException("This file has no date and amount columns that FinLog recognises.")
        val columns = columnsOf(rows[headerIndex])!!

        var unread = 0
        val printed = rows.drop(headerIndex + 1).mapNotNull { row ->
            fun cell(index: Int?) = index?.let(row::getOrNull)?.trim().orEmpty()
            fun amount(index: Int?) = moneyOf(cell(index), currencyCode)
            val date = ReceiptDateExtractor.findFirst(listOf(cell(columns.date))) ?: return@mapNotNull null
            val paidOut = amount(columns.out)?.takeUnless { it.isZero }
            val paidIn = amount(columns.into)?.takeUnless { it.isZero }
            val single = amount(columns.amount)?.takeUnless { it.isZero }
            val type = cell(columns.type).lowercase()
            val (direction, value) = when {
                paidOut != null && paidIn == null -> Direction.OUT to paidOut
                paidIn != null && paidOut == null -> Direction.IN to paidIn
                single != null && (type.startsWith("c") || type.startsWith("dep")) -> Direction.IN to single
                single != null && (type.startsWith("d") || type.startsWith("w")) -> Direction.OUT to single
                // Without a type, a sign is all there is, and banks disagree on what it means
                single != null -> Direction.UNKNOWN to single
                else -> { unread++; return@mapNotNull null }
            }
            StatementRow(date, cell(columns.description), value.absolute(), direction, amount(columns.balance))
        }
        if (printed.isEmpty()) throw StatementException("No transactions found in this file.")

        fun links(list: List<StatementRow>) = list.zipWithNext { a, b -> follows(a, b) }
        val hasBalances = printed.all { it.balance != null }
        val isReversed = if (hasBalances) {
            links(printed.reversed()).count { it } > links(printed).count { it }
        } else {
            printed.first().date > printed.last().date
        }
        val ordered = if (isReversed) printed.reversed() else printed
        val broken = if (hasBalances) links(ordered).indexOf(false) else -1
        val proven = if (!hasBalances) ordered else ordered.mapIndexed { index, row ->
            val before = ordered.getOrNull(index - 1)?.balance
            if (row.direction != Direction.UNKNOWN || before == null || !follows(ordered[index - 1], row)) row
            else row.copy(direction = if (row.balance!! < before) Direction.OUT else Direction.IN)
        }

        val check = when {
            broken >= 0 -> StatementCheck.Failed("The balance stops adding up at ${describeStatementRow(ordered[broken + 1])}. A row there may be missing.")
            unread > 0 -> StatementCheck.Failed("$unread dated ${if (unread == 1) "row" else "rows"} had no readable amount.")
            hasBalances && ordered.size > 1 -> StatementCheck.Passed("Every balance adds up")
            else -> StatementCheck.Passed("Every row of the file was read. It has no balances to check against")
        }
        val preamble = rows.take(headerIndex + 1).flatten().joinToString(" ").lowercase()
        return Statement(isCard = !hasBalances && "card" in preamble, rows = proven, check = check)
    }

    private fun follows(before: StatementRow, row: StatementRow): Boolean {
        val change = row.balance!! - before.balance!!
        return change.absolute() == row.amount && when (row.direction) {
            Direction.OUT -> change.isNegative
            Direction.IN -> !change.isNegative
            Direction.UNKNOWN -> true
        }
    }

    private fun columnsOf(header: List<String>): Columns? {
        val names = header.map { it.trim().lowercase() }
        val used = mutableSetOf<Int>()
        fun take(pattern: Regex): Int? = names.indices.firstOrNull { it !in used && pattern.containsMatchIn(names[it]) }?.also { used += it }
        // "Value date" is when interest counts from, so any other date comes first
        val date = names.indices.filter { dateName.containsMatchIn(names[it]) }.minByOrNull { if ("value" in names[it]) 1 else 0 } ?: return null
        used += names.indices.filter { dateName.containsMatchIn(names[it]) }
        val balance = take(balanceName)
        val type = take(typeName)
        val out = take(outName)
        val into = take(inName)
        val amount = take(amountName)
        val description = take(descriptionName)
        if (amount == null && (out == null || into == null)) return null
        return Columns(date, description, out.takeIf { into != null }, into.takeIf { out != null }, amount, type, balance)
    }

    private fun moneyOf(text: String, currencyCode: String): Money? {
        val isNegative = text.startsWith("-") || text.startsWith("(") || text.endsWith("dr", ignoreCase = true)
        val digits = text.filter { it.isDigit() || it == '.' || it == ',' }.trimStart('.')
        val value = Money.fromInput(digits, currencyCode) ?: return null
        return if (isNegative) Money(-value.minorUnits, currencyCode) else value
    }

    /** Commas, semicolons or tabs between cells, with quoted cells free to contain any of them. */
    private fun cells(text: String): List<List<String>> {
        val separator = listOf(',', ';', '\t').maxBy { candidate -> text.count { it == candidate } }
        val rows = mutableListOf<List<String>>()
        var row = mutableListOf<String>()
        val cell = StringBuilder()
        var isQuoted = false
        var index = 0
        fun endRow() {
            row += cell.toString(); cell.clear()
            if (row.any { it.isNotBlank() }) rows += row
            row = mutableListOf()
        }
        while (index < text.length) {
            val char = text[index]
            when {
                isQuoted && char == '"' && text.getOrNull(index + 1) == '"' -> { cell.append('"'); index++ }
                char == '"' && (isQuoted || cell.isBlank()) -> isQuoted = !isQuoted
                !isQuoted && char == separator -> { row += cell.toString(); cell.clear() }
                !isQuoted && (char == '\n' || char == '\r') -> endRow()
                else -> cell.append(char)
            }
            index++
        }
        endRow()
        return rows
    }
}
