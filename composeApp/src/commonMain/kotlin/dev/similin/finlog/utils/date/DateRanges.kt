package dev.similin.finlog.utils.date

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus
import kotlinx.datetime.plus

data class DateRange(val start: LocalDate, val end: LocalDate)

fun currentMonthRange(today: LocalDate): DateRange =
    DateRange(start = today.firstOfMonth(), end = today)

/** The full previous calendar month, start to last day - not "30 days ago". */
fun previousMonthRange(today: LocalDate): DateRange =
    monthRange(today.firstOfMonth().minus(1, DateTimeUnit.MONTH))

/** The whole calendar month [date] falls in. */
fun monthRange(date: LocalDate): DateRange {
    val start = date.firstOfMonth()
    return DateRange(start = start, end = start.plus(1, DateTimeUnit.MONTH).minus(1, DateTimeUnit.DAY))
}

/** Stands for a month wherever one is kept as a date. */
fun LocalDate.firstOfMonth(): LocalDate = LocalDate(year, month, 1)
