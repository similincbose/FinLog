package dev.similin.finlog.data.models

import dev.similin.finlog.utils.money.MoneyFormatter

sealed interface SplitResult {
    data object NotSplit : SplitResult
    data class Valid(val input: SplitInput) : SplitResult
    data class Invalid(val message: String) : SplitResult
}

/**
 * The split part of an expense form while it is being filled in, shared by Add
 * Expense and Receipt Review. People are referred to by id, and null means "you".
 * [people] is everyone saved; only those sharing or paying are on this bill.
 */
data class SplitDraft(
    val people: List<Person> = emptyList(),
    val isOn: Boolean = false,
    val paidBy: Long? = null,
    val sharers: Set<Long?> = setOf(null),
    val isCustom: Boolean = false,
    val customTexts: Map<Long?, String> = emptyMap()
) {

    companion object {
        /** Reopens a saved expense's split. Amounts that aren't an equal division come back as custom. */
        fun from(split: ExpenseSplit?, amount: Money, people: List<Person>): SplitDraft {
            if (split == null) return SplitDraft(people)
            val saved: Map<Long?, Money> = buildMap {
                // When someone else paid, you are always a sharer, even of nothing
                if (!split.myShare.isZero || split.paidBy != null) put(null, split.myShare)
                split.shares.forEach { put(it.person.id, it.share) }
            }
            val draft = SplitDraft(people, isOn = true, paidBy = split.paidBy?.id, sharers = saved.keys)
            if (draft.equalShares(amount) == saved) return draft
            return draft.copy(isCustom = true, customTexts = saved.mapValues { MoneyFormatter.formatForInput(it.value) })
        }
    }

    /** You first, then everyone else in list order. */
    private val orderedSharers: List<Long?> = (listOf(null) + people.map { it.id }).filter { it in sharers }

    /** The people on this bill. Someone who paid stays on it even when they share none of it. */
    val onBill: List<Person> = people.filter { it.id in sharers || it.id == paidBy }

    /** Saved people who could be put on this bill. Never added without being chosen. */
    val suggestions: List<Person> = people - onBill.toSet()

    fun turnedOn(on: Boolean): SplitDraft = copy(isOn = on)

    fun toggled(id: Long?): SplitDraft = copy(sharers = if (id in sharers) sharers - id else sharers + id)

    /** A person added from the form is there because they shared this expense. */
    fun withPersonNamed(name: String, people: List<Person>): SplitDraft {
        val person = people.first { it.name.equals(name, ignoreCase = true) }
        return copy(people = people, isOn = true, sharers = sharers + person.id)
    }

    /** Custom amounts start from the equal ones, so only the differences need typing. */
    fun customised(custom: Boolean, amount: Money?): SplitDraft = copy(
        isCustom = custom,
        customTexts = if (custom && amount != null) {
            equalShares(amount).mapValues { MoneyFormatter.formatForInput(it.value) }
        } else {
            customTexts
        }
    )

    fun equalShares(amount: Money): Map<Long?, Money> {
        if (orderedSharers.isEmpty()) return emptyMap()
        return orderedSharers.zip(amount.splitEqually(orderedSharers.size)).toMap()
    }

    /** What is still to be handed out between the custom amounts; negative when they add up to too much. */
    fun unassigned(amount: Money): Money =
        orderedSharers.fold(amount) { left, id -> left - (customShare(id, amount.currencyCode) ?: Money.zero(amount.currencyCode)) }

    private fun customShare(id: Long?, currencyCode: String): Money? {
        val text = customTexts[id].orEmpty()
        return if (text.isBlank()) Money.zero(currencyCode) else Money.fromInput(text, currencyCode)
    }

    fun resolve(amount: Money): SplitResult {
        if (!isOn) return SplitResult.NotSplit
        if (sharers.isEmpty()) return SplitResult.Invalid("Choose who shared this")
        if (paidBy == null && sharers == setOf<Long?>(null)) return SplitResult.Invalid("Choose someone to split with")
        if (paidBy != null && null !in sharers) {
            return SplitResult.Invalid("Include yourself, or this expense isn't yours to log")
        }

        val shares = if (isCustom) {
            val left = unassigned(amount)
            if (!left.isZero) {
                val off = MoneyFormatter.format(left.absolute())
                return SplitResult.Invalid(if (left.isNegative) "Shares are $off too much" else "$off still to assign")
            }
            orderedSharers.associateWith {
                customShare(it, amount.currencyCode) ?: return SplitResult.Invalid("Enter a valid amount for each person")
            }
        } else {
            equalShares(amount)
        }
        return SplitResult.Valid(
            SplitInput(
                paidByPersonId = paidBy,
                myShare = shares[null] ?: Money.zero(amount.currencyCode),
                shares = buildMap { shares.forEach { (id, share) -> if (id != null) put(id, share) } }
            )
        )
    }
}
