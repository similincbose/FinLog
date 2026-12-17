package dev.similin.finlog.ui.settings

import dev.similin.finlog.ui.backup.logDriveAccess
import dev.similin.finlog.ui.backup.logDriveError
import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.NoAnalytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.UserProperties
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.DriveBackup
import dev.similin.finlog.data.backup.GoogleDriveApis
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.ui.backup.DriveAccess
import dev.similin.finlog.utils.export.CsvExporter
import dev.similin.finlog.utils.share.ShareService
import kotlin.time.Instant

class SettingsViewModel(
    val prefs: AppPreference,
    private val expenseRepository: ExpenseRepository,
    private val shareService: ShareService,
    private val backups: BackupRepository,
    private val driveBackup: DriveBackup,
    private val analytics: Analytics = NoAnalytics
) : ViewModel() {

    /** A backup read from Drive, waiting for the user to confirm replacing this phone's expenses. */
    data class PendingRestore(val found: DriveBackup.Found, val expensesOnPhone: Int)

    data class SettingsUiState(
        val themeMode: String,
        val currencyCode: String,
        val isExporting: Boolean = false,
        val isDriveWorking: Boolean = false,
        val lastDriveBackup: Instant? = null,
        val driveAutoBackup: Boolean = false,
        val pendingRestore: PendingRestore? = null,
        val shareUsageData: Boolean = true,
        val message: String? = null
    )

    var uiState = mutableStateOf(
        SettingsUiState(
            themeMode = prefs.themeMode,
            currencyCode = prefs.currencyCode,
            lastDriveBackup = driveBackup.lastBackupAt,
            driveAutoBackup = prefs.driveAutoBackup,
            shareUsageData = prefs.shareUsageData
        )
    )
        private set

    init {
        analytics.setCollectionEnabled(prefs.shareUsageData)
        // This ViewModel lives as long as the app, so the user's set-up is reported from here
        analytics.setUserProperty(UserProperties.THEME, prefs.themeMode.lowercase())
        analytics.setUserProperty(UserProperties.CURRENCY, prefs.currencyCode)
        analytics.setUserProperty(UserProperties.DRIVE_AUTO_BACKUP, onOff(prefs.driveAutoBackup))
        // For the same reason this runs once each time the app is opened
        viewModelScope.launch { runCatching { expenseRepository.removeUnusedPhotos() } }
        viewModelScope.launch {
            analytics.setUserProperty(UserProperties.EXPENSE_COUNT, UserProperties.expenseCount(backups.expenseCount()))
        }
    }

    private fun onOff(value: Boolean) = if (value) "on" else "off"

    /** For a setting that reports are also grouped by. */
    private fun trackSetting(property: String, value: String) {
        analytics.log(Events.SETTING_CHANGED, Params.SETTING to property, Params.VALUE to value)
        analytics.setUserProperty(property, value)
    }

    /** Turning it off is the last thing logged; turning it on is the first. */
    fun setShareUsageData(enabled: Boolean) {
        if (enabled) analytics.setCollectionEnabled(true)
        analytics.log(Events.SETTING_CHANGED, Params.SETTING to "share_usage_data", Params.VALUE to onOff(enabled))
        if (!enabled) analytics.setCollectionEnabled(false)
        prefs.shareUsageData = enabled
        uiState.value = uiState.value.copy(shareUsageData = enabled)
    }

    fun setThemeMode(mode: String) {
        trackSetting(UserProperties.THEME, mode.lowercase())
        prefs.themeMode = mode
        uiState.value = uiState.value.copy(themeMode = mode)
    }

    fun setCurrencyCode(code: String) {
        trackSetting(UserProperties.CURRENCY, code)
        prefs.currencyCode = code
        uiState.value = uiState.value.copy(currencyCode = code)
    }

    fun exportCsv() {
        if (uiState.value.isExporting) return
        uiState.value = uiState.value.copy(isExporting = true)

        viewModelScope.launch {
            val expenses = expenseRepository.getFiltered()
            val csv = CsvExporter.build(expenses)
            shareService.share(csv, "finlog_expenses.csv")
            analytics.log(Events.EXPENSES_EXPORTED, Params.COUNT to expenses.size)
            uiState.value = uiState.value.copy(isExporting = false)
        }
    }

    fun setDriveAutoBackup(enabled: Boolean) {
        trackSetting(UserProperties.DRIVE_AUTO_BACKUP, onOff(enabled))
        prefs.driveAutoBackup = enabled
        uiState.value = uiState.value.copy(driveAutoBackup = enabled)
    }

    fun refreshLastBackup() {
        uiState.value = uiState.value.copy(lastDriveBackup = driveBackup.lastBackupAt)
    }

    /** [access] comes from the screen, which owns the Google sign-in. */
    fun backUpToDrive(access: suspend () -> DriveAccess) = withDrive(Events.DRIVE_BACKUP) {
        withAccess(Events.DRIVE_BACKUP, access) { token ->
            val isSaved = driveBackup.backUp(token)
            analytics.log(Events.DRIVE_BACKUP, Params.RESULT to if (isSaved) Results.DONE else Results.EMPTY, Params.SOURCE to Sources.MANUAL)
            if (isSaved) {
                refreshLastBackup()
                "Backed up to Google Drive"
            } else {
                "There are no expenses to back up yet"
            }
        }
    }

    fun findDriveBackup(access: suspend () -> DriveAccess) = withDrive(Events.DRIVE_RESTORE) {
        withAccess(Events.DRIVE_RESTORE, access) { token ->
            val found = driveBackup.find(token)
            analytics.log(Events.DRIVE_RESTORE, Params.RESULT to if (found == null) Results.NO_BACKUP else Results.FOUND, Params.SOURCE to Sources.MANUAL)
            if (found == null) return@withAccess "There's no backup in Google Drive yet"
            uiState.value = uiState.value.copy(pendingRestore = PendingRestore(found, backups.expenseCount()))
            null
        }
    }

    fun confirmRestore() {
        val pending = uiState.value.pendingRestore ?: return
        uiState.value = uiState.value.copy(pendingRestore = null)
        withDrive(Events.DRIVE_RESTORE) {
            driveBackup.restore(pending.found)
            analytics.log(Events.DRIVE_RESTORE, Params.RESULT to Results.DONE, Params.SOURCE to Sources.MANUAL)
            uiState.value = uiState.value.copy(currencyCode = prefs.currencyCode)
            "Expenses restored from Google Drive"
        }
    }

    fun cancelRestore() {
        uiState.value = uiState.value.copy(pendingRestore = null)
    }

    fun consumeMessage() {
        uiState.value = uiState.value.copy(message = null)
    }

    private suspend fun withAccess(
        event: String,
        access: suspend () -> DriveAccess,
        action: suspend (token: String) -> String?
    ): String? = when (val granted = access().also { analytics.logDriveAccess(event, it, Sources.MANUAL) }) {
        is DriveAccess.Granted -> action(granted.token)
        DriveAccess.Cancelled -> null
        DriveAccess.NeedsConsent -> "Allow access to Google Drive to continue."
        is DriveAccess.Unavailable -> granted.message
    }

    /** Runs one Drive action at a time and shows the message it ends with, if any. [event] is what a failure is logged as. */
    private fun withDrive(event: String, action: suspend () -> String?) {
        if (uiState.value.isDriveWorking) return
        uiState.value = uiState.value.copy(isDriveWorking = true)
        viewModelScope.launch {
            val message = try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: GoogleDriveApis.DriveException) {
                analytics.logDriveError(event, error, Sources.MANUAL)
                when {
                    "accessNotConfigured" in error.message.orEmpty() ->
                        "The Google Drive API isn't turned on for this app in Google Cloud yet."
                    "storageQuotaExceeded" in error.message.orEmpty() -> "Your Google Drive is full."
                    error.status == 401 || error.status == 403 -> "Google Drive refused access. Try again."
                    else -> "Google Drive couldn't be reached (${error.status})."
                }
            } catch (error: BackupRepository.UnreadableBackupException) {
                analytics.logDriveError(event, error, Sources.MANUAL)
                error.message
            } catch (error: Exception) {
                analytics.logDriveError(event, error, Sources.MANUAL)
                "Google Drive couldn't be reached. Check your connection."
            }
            uiState.value = uiState.value.copy(isDriveWorking = false, message = message)
        }
    }
}
