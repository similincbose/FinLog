package dev.similin.finlog.utils.statement

import dev.similin.finlog.data.models.Money
import kotlinx.datetime.LocalDate

/** Which way money moved. UNKNOWN when the statement doesn't make it certain. */
enum class Direction { OUT, IN, UNKNOWN }

data class StatementRow(
    val date: LocalDate,
    val description: String,
    /** Always positive; [direction] says which way it went. */
    val amount: Money,
    val direction: Direction,
    /** The running balance after this row, which card statements don't print. */
    val balance: Money?
)

/** Whether the rows agree with the statement's own arithmetic. */
sealed interface StatementCheck {
    val message: String

    data class Passed(override val message: String) : StatementCheck
    data class Failed(override val message: String) : StatementCheck
}

/** A bank or card statement as read from its file, oldest row first. */
data class Statement(val isCard: Boolean, val rows: List<StatementRow>, val check: StatementCheck) {
    val from: LocalDate get() = rows.minOf { it.date }
    val to: LocalDate get() = rows.maxOf { it.date }
}

/** Why a file can't be imported, worded for the user. */
class StatementException(message: String) : Exception(message)

/** The PDF is locked. [wasWrong] when a password was given and didn't open it. */
class StatementPasswordException(val wasWrong: Boolean) : Exception()

/** One word of a PDF and where it sits, in points with y growing downwards. */
data class StatementWord(
    val text: String,
    val page: Int,
    val left: Double,
    val right: Double,
    val y: Double,
    val height: Double
)

/** Reads the text a PDF carries. It never guesses at pictures of text, so every digit is exact. */
interface StatementPdfReader {
    /** Throws [StatementPasswordException] when the file is locked. */
    suspend fun read(bytes: ByteArray, password: String?): List<StatementWord>
}
