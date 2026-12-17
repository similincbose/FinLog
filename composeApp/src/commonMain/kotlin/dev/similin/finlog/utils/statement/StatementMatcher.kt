package dev.similin.finlog.utils.statement

import dev.similin.finlog.data.models.Category
import dev.similin.finlog.data.models.CategoryIconKey
import dev.similin.finlog.data.models.DefaultCategories
import dev.similin.finlog.data.models.DefaultPaymentMethods
import dev.similin.finlog.data.models.Expense
import dev.similin.finlog.data.models.PaymentMethod
import dev.similin.finlog.data.models.Person
import dev.similin.finlog.data.models.Settlement
import dev.similin.finlog.utils.date.asRelativeLabel
import kotlinx.datetime.daysUntil
import kotlin.math.abs

/** Where a statement row stands against what FinLog already has. */
sealed interface RowStatus {
    /** Nothing to add. [expenseId] is null when it is a recorded settlement. */
    data class Recorded(val label: String, val expenseId: Long?) : RowStatus
    data object Missing : RowStatus
    /** [possible] is an expense it could be, for the user to confirm. */
    data class Unsure(val reason: String, val possible: Expense? = null) : RowStatus
    data object MoneyIn : RowStatus
}

data class StatementEntry(
    val row: StatementRow,
    /** Recognises this row when the same or an overlapping statement is imported again. */
    val key: String,
    val status: RowStatus,
    val merchant: String,
    val categoryId: Long,
    val paymentMethodId: Long
)

class StatementMatcher(
    private val expenses: List<Expense>,
    private val settlements: List<Settlement>,
    private val people: List<Person>,
    private val categories: List<Category>,
    private val paymentMethods: List<PaymentMethod>,
    /** Row key to the expense it was recorded as, from earlier imports. */
    private val links: Map<String, Long>
) {

    private companion object {
        /** Cards post days after the purchase, while an expense is logged at most a day or so late. */
        val WINDOW = -2..5

        val cardBill = Regex("""credit card|card payment|cc payment|card bill|\bcred\b|billdesk.*card""", RegexOption.IGNORE_CASE)
        val cash = Regex("""\batm\b|\batw\b|\bnwd\b|\beaw\b|cash wd|cash withdrawal""", RegexOption.IGNORE_CASE)
        val ownMoney = Regex("""\bself\b|own account|fixed deposit|\bfd\b|\bsip\b|mutual fund|zerodha|groww""", RegexOption.IGNORE_CASE)
    }

    private val byId = expenses.associateBy { it.id }
    private val yours = expenses.filter { it.split?.paidBy == null }

    fun match(statement: Statement): List<StatementEntry> {
        val keys = keysOf(statement.rows)
        val statuses = arrayOfNulls<RowStatus>(statement.rows.size)
        val linkedIds = links.values.toSet()
        val taken = mutableSetOf<Long>()

        statement.rows.forEachIndexed { index, row ->
            val known = links[keys[index]]?.let(byId::get)
            if (known != null) {
                statuses[index] = RowStatus.Recorded(nameOf(known), known.id)
                taken += known.id
            } else if (row.direction == Direction.IN) {
                statuses[index] = RowStatus.MoneyIn
            }
        }

        // Closest date first, then a shared name, so each expense goes to the row it fits best
        val pairs = statement.rows.indices.filter { statuses[it] == null && statement.rows[it].direction == Direction.OUT }
            .flatMap { index -> candidates(statement.rows[index]).map { index to it } }
        val sure = pairs.filter { (index, expense) -> expense.id !in linkedIds && isSure(statement.rows[index], expense) }
            .sortedWith(compareBy({ (index, expense) -> daysApart(statement.rows[index], expense) }, { (index, expense) -> if (sharesName(statement.rows[index], expense)) 0 else 1 }))
        for ((index, expense) in sure) {
            if (statuses[index] != null || expense.id in taken) continue
            statuses[index] = RowStatus.Recorded(nameOf(expense), expense.id)
            taken += expense.id
        }

        return statement.rows.mapIndexed { index, row ->
            val merchant = merchantOf(row.description)
            StatementEntry(
                row = row,
                key = keys[index],
                status = statuses[index] ?: judge(row, statement.isCard, taken + linkedIds),
                merchant = merchant,
                categoryId = categoryFor(merchant, row.description),
                paymentMethodId = paymentMethodFor(row.description, statement.isCard)
            )
        }
    }

    private fun judge(row: StatementRow, isCard: Boolean, taken: Set<Long>): RowStatus {
        settlements.firstOrNull { it.received.isNegative && it.received.absolute() == row.amount && abs(it.date.daysUntil(row.date)) <= 3 }
            ?.let { return RowStatus.Recorded("Settled with ${it.person.name}", null) }

        if (row.direction == Direction.UNKNOWN) return RowStatus.Unsure("The statement doesn't show whether this is money out or money in.")

        val similar = candidates(row).minByOrNull { daysApart(row, it) }
        if (similar != null) {
            val label = "${nameOf(similar)} on ${similar.date.asRelativeLabel()}"
            return if (similar.id in taken) {
                RowStatus.Unsure("Same amount as $label, which is matched to another payment. Add it if this is a second one.")
            } else {
                RowStatus.Unsure("Could be $label.", similar)
            }
        }

        expenses.firstOrNull { it.split?.paidBy != null && it.spent == row.amount && it.date.daysUntil(row.date) in 0..31 }?.let {
            return RowStatus.Unsure("Same as your share of ${nameOf(it)}, which ${it.split!!.paidBy!!.name} paid. If this paid them back, settle that bill instead.")
        }
        people.firstOrNull { wordsOf(row.description).containsAll(wordsOf(it.name)) }?.let {
            return RowStatus.Unsure("Paid to ${it.name}. If this settled a split, record it under Balances instead.")
        }
        return when {
            !isCard && cardBill.containsMatchIn(row.description) ->
                RowStatus.Unsure("Looks like a card bill payment. What you bought is on the card's own statement.")
            emiPrincipal.containsMatchIn(row.description) ->
                RowStatus.Unsure("EMI instalment for something you bought earlier. Leave it out if you already logged that purchase in full.")
            cash.containsMatchIn(row.description) -> RowStatus.Unsure("Cash withdrawal. You may already log what the cash buys.")
            ownMoney.containsMatchIn(row.description) -> RowStatus.Unsure("Looks like a transfer to yourself or an investment.")
            else -> RowStatus.Missing
        }
    }

    /** Expenses you paid in full that this row could be, split or not: a statement shows the whole bill. */
    private fun candidates(row: StatementRow): List<Expense> =
        yours.filter { it.amount == row.amount && it.date.daysUntil(row.date) in WINDOW }

    private fun isSure(row: StatementRow, expense: Expense) = daysApart(row, expense) <= 1 || sharesName(row, expense)

    private fun daysApart(row: StatementRow, expense: Expense) = abs(expense.date.daysUntil(row.date))

    private fun sharesName(row: StatementRow, expense: Expense): Boolean {
        val name = wordsOf(expense.merchant.orEmpty()).filter { it.length >= 4 }
        return name.any { it in wordsOf(row.description) }
    }

    private fun wordsOf(text: String) = text.lowercase().split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }.toSet()

    private fun nameOf(expense: Expense) = expense.merchant?.takeIf { it.isNotBlank() } ?: expense.category.name

    private fun keysOf(rows: List<StatementRow>): List<String> {
        val seen = mutableMapOf<String, Int>()
        return rows.map { row ->
            // A balance makes a row unique and reads the same from PDF and CSV; without one the description has to do
            val mark = row.balance?.minorUnits?.toString() ?: row.description.lowercase().filter { it.isLetterOrDigit() }.take(40)
            val base = "${row.date}|${row.amount.minorUnits}|$mark"
            val count = seen.getOrElse(base) { 0 } + 1
            seen[base] = count
            "$base|$count"
        }
    }

    private fun categoryFor(merchant: String, description: String): Long {
        val name = merchant.lowercase()
        // Unnamed payments share a label but not a payee, so one says nothing about the next
        if (merchant != UNNAMED_UPI) {
            expenses.filter { it.merchant?.lowercase() == name }.maxByOrNull { it.date }?.let { return it.category.id }
        }
        val text = "$merchant $description"
        val key = categoryKeyFor(text)
        return (categories.firstOrNull { it.iconKey == key }
            ?: categories.firstOrNull { it.name == DefaultCategories.FALLBACK_NAME }
            ?: categories.first()).id
    }

    private fun paymentMethodFor(description: String, isCard: Boolean): Long {
        val text = description.lowercase()
        val wanted = when {
            isCard -> "Credit Card"
            "upi" in text -> "UPI"
            Regex("""\bpos\b|debit card|\becom\b""").containsMatchIn(text) -> "Debit Card"
            cash.containsMatchIn(text) -> "Cash"
            else -> "Bank Transfer"
        }
        return (paymentMethods.firstOrNull { it.name.equals(wanted, ignoreCase = true) }
            ?: paymentMethods.firstOrNull { it.name == DefaultPaymentMethods.FALLBACK_NAME }
            ?: paymentMethods.first()).id
    }
}

private val bankNoise = setOf(
    "upi", "dr", "cr", "p2m", "p2a", "pos", "imps", "neft", "rtgs", "payment", "pay", "to", "by", "from", "ecom", "pur", "purchase",
    "inb", "mob", "ach", "nach", "bil", "onl", "billpay", "transfer", "wdl", "tfr", "debit", "card", "ref", "no", "mmt", "ib", "nb"
)

/** Words a business carries in its registered name but nobody calls it by. */
private val companyWords = setOf("ltd", "limited", "pvt", "private", "llp", "inc")

private const val UNNAMED_UPI = "UPI payment"

/** Names banks print as codes. */
private val knownNames = listOf("kmrl" to "Kochi Metro", "bbnow" to "BB Now", "irctc" to "IRCTC")

private val emi = Regex("""(?<![a-z])(smart ?)?emi(?![a-z])""", RegexOption.IGNORE_CASE)
private val emiPrincipal = Regex("""(?<![a-z])(?:smart ?)?emi(?![a-z]).*(?<![a-z])prin""", RegexOption.IGNORE_CASE)
private val emiInterest = Regex("""(?<![a-z])(?:smart ?)?emi(?![a-z]).*(?<![a-z])int""", RegexOption.IGNORE_CASE)

private val categoryWords = listOf(
    CategoryIconKey.TRANSPORT to "uber|ola|rapido|metro|kmrl|bmrcl|dmrc|petrol|fuels?|petroleum|hpcl|bpcl|iocl|indian oil|parking|fastag|toll",
    CategoryIconKey.FOOD to "swiggy|zomato|restaurant|cafe|hotel|bakery|foods?|eatery|dominos|pizza|kfc|mcdonald|grocer(?:y|ies)|" +
        "super ?market|hyper ?market|bigbasket|bbnow|bb now|blinkit|zepto|milk|chicken|meat|fish|fruits?|vegetables?",
    CategoryIconKey.TRAVEL to "irctc|railway|airlines?|indigo|makemytrip|goibibo|redbus|oyo|airbnb",
    CategoryIconKey.SUBSCRIPTIONS to "netflix|spotify|prime video|hotstar|youtube|google play|apple\\.com|subscription",
    CategoryIconKey.SHOPPING to "amazon|flipkart|myntra|ajio|meesho|nykaa|stores?|mart|textiles?",
    CategoryIconKey.BILLS to "airtel|jio|vodafone|bsnl|electricity|kseb|bescom|broadband|water|insurance|lic|rent|recharge|gas|(?:smart ?)?emi",
    CategoryIconKey.HEALTH to "hospital|pharmacy|medicals?|clinic|apollo|medplus|pharmeasy|labs?|diagnostics?",
    CategoryIconKey.ENTERTAINMENT to "bookmyshow|pvr|inox|cinemas?|movies?",
    CategoryIconKey.EDUCATION to "school|college|university|udemy|coursera|tuition|books?"
).map { (key, words) -> key to Regex("""(?<![a-z])(?:$words)(?![a-z])""") }

/** The icon key of the category a payment's wording points to, or null when it says nothing. */
internal fun categoryKeyFor(text: String): String? =
    text.lowercase().let { lower -> categoryWords.firstOrNull { (_, words) -> words.containsMatchIn(lower) }?.first }

/** "UPI-SWIGGY LTD-swiggy@icici-ICIC0001234-5123" says "Swiggy" between the bank's codes. */
internal fun merchantOf(description: String): String {
    val lower = description.lowercase()
    knownNames.firstOrNull { (code, _) -> Regex("""(?<![a-z])$code(?![a-z])""").containsMatchIn(lower) }?.let { return it.second }
    emi.find(description)?.let { match ->
        val name = if (match.groupValues[1].isEmpty()) "EMI" else "Smart EMI"
        if (emiPrincipal.containsMatchIn(description)) return "$name principal"
        if (emiInterest.containsMatchIn(description)) return "$name interest"
    }

    val parts = description.split('-', '/', '*', '|', ':', '_').map { part ->
        part.split(' ')
            .filter { word -> word.count(Char::isDigit) < 4 && '@' !in word && "xxx" !in word.lowercase() }
            .dropWhile { it.isBlank() || it.lowercase() in bankNoise }
            .dropLastWhile { it.isBlank() || it.lowercase().trim('.', ',') in companyWords }
            .joinToString(" ").trim(' ', ',', '.')
    }
    val name = parts.firstOrNull { part -> part.count(Char::isLetter) >= 3 }
        // Only a payment id is left, which says nothing to a person
        ?: if (Regex("""(?<![a-z])upi(?![a-z])""").containsMatchIn(lower)) UNNAMED_UPI else description
    val short = name.replace(Regex(" +"), " ").take(40).trim()
    return if (short == short.uppercase()) short.lowercase().split(' ').joinToString(" ") { it.replaceFirstChar(Char::uppercase) } else short
}
