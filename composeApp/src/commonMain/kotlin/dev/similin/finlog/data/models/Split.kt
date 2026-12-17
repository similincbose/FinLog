package dev.similin.finlog.data.models

import kotlinx.datetime.LocalDate

/** Someone expenses are split with. The phone's owner is not a Person; a null id stands for "you". */
data class Person(val id: Long, val name: String)

data class PersonShare(val person: Person, val share: Money)

/** How a split expense was divided. [myShare] and [shares] add up to the expense's amount. */
data class ExpenseSplit(
    /** Null when you paid. */
    val paidBy: Person?,
    val myShare: Money,
    /** The other people's parts. Left empty in lists, where only your own part is shown. */
    val shares: List<PersonShare>
)

/** What a form hands to the repository for a split expense. */
data class SplitInput(val paidByPersonId: Long?, val myShare: Money, val shares: Map<Long, Money>)

/** Positive [amount]: they owe you. Negative: you owe them. */
data class Balance(val person: Person, val amount: Money)

data class Settlement(
    val id: Long,
    val person: Person,
    /** Positive when they paid you, negative when you paid them. */
    val received: Money,
    val date: LocalDate,
    /** What the bill it settled is called, or null when it went towards the whole balance. */
    val expenseName: String? = null
)

/**
 * What one bill leaves between you and [person]. Positive [remaining]: they owe
 * you. Negative: you owe them. Zero: settled by [settlements], newest first.
 */
data class BillDebt(val person: Person, val remaining: Money, val settlements: List<Settlement>)

/**
 * Everyone this bill puts in debt with you, and what is left after [settlements]
 * made for it. Editing a settled bill leaves the difference open again, also for
 * someone no longer on it.
 */
fun Expense.debts(settlements: List<Settlement>): List<BillDebt> {
    val currency = amount.currencyCode
    val owed: Map<Person, Money> = when {
        split == null -> emptyMap()
        split.paidBy == null -> split.shares.associate { it.person to it.share }
        else -> mapOf(split.paidBy to Money.zero(currency) - split.myShare)
    }
    val paid = settlements.filter { it.received.currencyCode == currency }.groupBy { it.person }
    return (owed.keys + paid.keys).map { person ->
        val payments = paid[person].orEmpty()
        BillDebt(
            person = person,
            remaining = payments.fold(owed[person] ?: Money.zero(currency)) { left, payment -> left - payment.received },
            settlements = payments
        )
    }.filter { !it.remaining.isZero || it.settlements.isNotEmpty() }
}

/** Divides [this] into [parts] that differ by at most one paisa and add up exactly. */
fun Money.splitEqually(parts: Int): List<Money> {
    require(parts > 0) { "Cannot split between nobody" }
    val base = minorUnits / parts
    val leftover = (minorUnits % parts).toInt()
    return List(parts) { index -> Money(base + if (index < leftover) 1 else 0, currencyCode) }
}
