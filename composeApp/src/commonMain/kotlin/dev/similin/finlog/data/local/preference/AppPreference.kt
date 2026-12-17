package dev.similin.finlog.data.local.preference

import com.russhwolf.settings.Settings

/** Wraps multiplatform settings so the rest of the app reads preferences as plain properties **/
class AppPreference(private val settings: Settings) {

    companion object {
        const val THEME_MODE = "THEME_MODE"
        const val CURRENCY_CODE = "CURRENCY_CODE"
        const val FIRST_TIME_LAUNCH = "FIRST_TIME_LAUNCH"

        const val SHARE_USAGE_DATA = "SHARE_USAGE_DATA"

        const val DRIVE_AUTO_BACKUP = "DRIVE_AUTO_BACKUP"
        const val DRIVE_LAST_BACKUP = "DRIVE_LAST_BACKUP"

        const val THEME_SYSTEM = "SYSTEM"
        const val THEME_LIGHT = "LIGHT"
        const val THEME_DARK = "DARK"

        const val DEFAULT_CURRENCY_CODE = "INR"
    }

    fun clearPreferences() {
        settings.clear()
    }

    var themeMode: String
        get() = settings.getString(THEME_MODE, THEME_SYSTEM)
        set(value) = settings.putString(THEME_MODE, value)

    var currencyCode: String
        get() = settings.getString(CURRENCY_CODE, DEFAULT_CURRENCY_CODE)
        set(value) = settings.putString(CURRENCY_CODE, value)

    var firstTimeLaunch: Boolean
        get() = settings.getBoolean(FIRST_TIME_LAUNCH, true)
        set(value) = settings.putBoolean(FIRST_TIME_LAUNCH, value)

    /** Whether usage events and crash reports go to Firebase. */
    var shareUsageData: Boolean
        get() = settings.getBoolean(SHARE_USAGE_DATA, true)
        set(value) = settings.putBoolean(SHARE_USAGE_DATA, value)

    /** Back up to Google Drive once a day when the app opens, if access was granted before. */
    var driveAutoBackup: Boolean
        get() = settings.getBoolean(DRIVE_AUTO_BACKUP, false)
        set(value) = settings.putBoolean(DRIVE_AUTO_BACKUP, value)

    /** When the last Drive backup finished, epoch millis; 0 when never. */
    var lastDriveBackupMillis: Long
        get() = settings.getLong(DRIVE_LAST_BACKUP, 0L)
        set(value) = settings.putLong(DRIVE_LAST_BACKUP, value)
}
