package dev.similin.finlog.analytics

import kotlin.jvm.JvmInline

/**
 * Every event the app logs. Firebase's limits: names up to 40 characters of
 * letters, digits and underscores, 25 parameters each, 500 names in all.
 * A parameter shows in Firebase's reports only once it's registered there as a
 * custom dimension or metric (50 of each), so reuse names before adding new ones.
 */
object Events {
    const val SCREEN_VIEW = "screen_view"
    const val TAB_SELECTED = "tab_selected"

    const val EXPENSE_SAVED = "expense_saved"
    const val EXPENSE_REJECTED = "expense_rejected"
    const val EXPENSE_DELETED = "expense_deleted"
    const val RECEIPT_SCANNED = "receipt_scanned"
    const val STATEMENT_READ = "statement_read"
    const val STATEMENT_IMPORTED = "statement_imported"

    const val SPLIT_SETTLED = "split_settled"
    const val SETTLEMENT_UNDONE = "settlement_undone"
    const val PERSON_CHANGED = "person_changed"
    const val CATEGORY_CHANGED = "category_changed"
    const val PAYMENT_METHOD_CHANGED = "payment_method_changed"

    const val SEARCH_USED = "search_used"
    const val FILTER_SELECTED = "filter_selected"
    const val MONTH_SELECTED = "month_selected"

    const val EXPENSES_EXPORTED = "expenses_exported"
    const val DRIVE_BACKUP = "drive_backup"
    const val DRIVE_RESTORE = "drive_restore"
    const val SETTING_CHANGED = "setting_changed"
}

/** The name of one detail sent with an event. Its own type, so a name typed out as text doesn't compile. */
@JvmInline
value class Param(val key: String)

/** Every detail an event can carry. Reuse one before adding another: Firebase reports on 50 at most. */
object Params {
    val ACTION = Param("action")
    val CODE = Param("code")
    val COUNT = Param("count")
    val FIELD = Param("field")
    val FILTER = Param("filter")
    val IS_CHECKED = Param("is_checked")
    val IS_NEW = Param("is_new")
    val IS_SPLIT = Param("is_split")
    val MATCHED = Param("matched")
    val MISSING = Param("missing")
    val MONTHS_AGO = Param("months_ago")
    val RESULT = Param("result")
    val SCREEN_CLASS = Param("screen_class")
    val SCREEN_NAME = Param("screen_name")
    val SETTING = Param("setting")
    val SOURCE = Param("source")
    val STATUS = Param("status")
    val TAB = Param("tab")
    val TYPE = Param("type")
    val UNCERTAIN = Param("uncertain")
    val VALUE = Param("value")
}

/** Where something was done from, for [Params.SOURCE], and where an error happened, for [Analytics.recordError]. */
object Sources {
    const val AUTOMATIC = "automatic"
    const val BACKUP = "backup"
    const val BALANCES = "balances"
    const val BILL = "bill"
    const val CAMERA = "camera"
    const val CRASH = "crash"
    const val DRIVE_SIGN_IN = "drive_sign_in"
    const val GALLERY = "gallery"
    const val MANUAL = "manual"
    const val RECEIPT = "receipt"
    const val STATEMENT = "statement"
    const val STATEMENT_SAVE = "statement_save"
}

/** How something ended, for [Params.RESULT]. */
object Results {
    const val CANCELLED = "cancelled"
    const val DONE = "done"
    const val DRIVE_ERROR = "drive_error"
    const val EMPTY = "empty"
    const val FAILED = "failed"
    const val FOUND = "found"
    const val LOCKED = "locked"
    const val NO_BACKUP = "no_backup"
    const val NO_CONSENT = "no_consent"
    const val SIGN_IN_CANCELLED = "sign_in_cancelled"
    const val SIGN_IN_UNAVAILABLE = "sign_in_unavailable"
    const val UNREADABLE = "unreadable"
    const val UNREACHABLE = "unreachable"
    const val WRONG_PASSWORD = "wrong_password"
}

/** What was done to a person, category or payment method, for [Params.ACTION]. */
object Actions {
    const val ADDED = "added"
    const val EDITED = "edited"
    const val REMOVED = "removed"
}

/** Facts attached to a crash report, beside every [UserProperties] value. */
object CrashKeys {
    const val SCREEN = "screen"
}

/** The user's set-up, attached to every event. Firebase allows 25, with values up to 36 characters. */
object UserProperties {
    const val THEME = "theme"
    const val CURRENCY = "currency"
    const val DRIVE_AUTO_BACKUP = "drive_auto_backup"
    const val EXPENSE_COUNT = "expense_count"
    /** "debug" or "release", so test builds can be filtered out of reports. */
    const val BUILD = "build"

    /** A range rather than a count, so people fall into a few comparable groups. */
    fun expenseCount(expenses: Int): String = when {
        expenses == 0 -> "0"
        expenses < 10 -> "1-9"
        expenses < 50 -> "10-49"
        expenses < 200 -> "50-199"
        else -> "200+"
    }
}
