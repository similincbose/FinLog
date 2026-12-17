package dev.similin.finlog.analytics

/**
 * Where usage events and crash reports go: Firebase on both platforms. Android
 * implements this in Kotlin, iOS in Swift (FirebaseAnalyticsClient.swift), so
 * keep the signatures simple. Call [log], not [logEvent]: it makes values safe.
 */
interface Analytics {
    /** [params] values are only String, Long or Double, all that Firebase accepts. */
    fun logEvent(name: String, params: Map<String, Any>)

    /** A fact about the user's set-up that every later event, and any crash report, can be grouped by. */
    fun setUserProperty(name: String, value: String?)

    /** A fact for crash reports alone, from [CrashKeys]. */
    fun setCrashKey(name: String, value: String)

    /**
     * A problem the app recovered from, listed in Crashlytics as a non-fatal.
     * [area] is from [Sources]. Only the error's type and stack are sent: a
     * message can quote a statement, a receipt or a saved expense.
     */
    fun recordError(area: String, error: Throwable)

    /**
     * Turns usage events and crash reports on or off; Firebase remembers it
     * across launches. Debug builds never send crash reports, whatever this says.
     */
    fun setCollectionEnabled(enabled: Boolean)
}

/** Tracks nothing: the default in tests. */
object NoAnalytics : Analytics {
    override fun logEvent(name: String, params: Map<String, Any>) = Unit
    override fun setUserProperty(name: String, value: String?) = Unit
    override fun setCrashKey(name: String, value: String) = Unit
    override fun recordError(area: String, error: Throwable) = Unit
    override fun setCollectionEnabled(enabled: Boolean) = Unit
}

private const val MAX_VALUE_LENGTH = 100

/**
 * Logs [name] (from [Events]) with [params] (named in [Params]), leaving out nulls.
 *
 * Never pass money or anything the user wrote, scanned or imported: amounts,
 * merchants, notes, people, category and payment method names, search text, file
 * names. Log counts and yes/no facts instead.
 */
fun Analytics.log(name: String, vararg params: Pair<Param, Any?>) {
    val safe = buildMap<String, Any> {
        params.forEach { (param, value) ->
            when (value) {
                null -> Unit
                is Boolean -> put(param.key, if (value) "yes" else "no")
                is Int -> put(param.key, value.toLong())
                is Long, is Double -> put(param.key, value)
                is Enum<*> -> put(param.key, value.name.lowercase())
                else -> put(param.key, value.toString().take(MAX_VALUE_LENGTH))
            }
        }
    }
    logEvent(name, safe)
}
