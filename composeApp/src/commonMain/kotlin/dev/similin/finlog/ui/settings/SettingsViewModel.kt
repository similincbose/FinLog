package dev.similin.finlog.ui.settings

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
    private val driveBackup: DriveBackup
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
        val message: String? = null
    )

    var uiState = mutableStateOf(
        SettingsUiState(
            themeMode = prefs.themeMode,
            currencyCode = prefs.currencyCode,
            lastDriveBackup = driveBackup.lastBackupAt,
            driveAutoBackup = prefs.driveAutoBackup
        )
    )
        private set

    fun setThemeMode(mode: String) {
        prefs.themeMode = mode
        uiState.value = uiState.value.copy(themeMode = mode)
    }

    fun setCurrencyCode(code: String) {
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
            uiState.value = uiState.value.copy(isExporting = false)
        }
    }

    fun setDriveAutoBackup(enabled: Boolean) {
        prefs.driveAutoBackup = enabled
        uiState.value = uiState.value.copy(driveAutoBackup = enabled)
    }

    fun refreshLastBackup() {
        uiState.value = uiState.value.copy(lastDriveBackup = driveBackup.lastBackupAt)
    }

    /** [access] comes from the screen, which owns the Google sign-in. */
    fun backUpToDrive(access: suspend () -> DriveAccess) = withDrive {
        withAccess(access) { token ->
            if (driveBackup.backUp(token)) {
                refreshLastBackup()
                "Backed up to Google Drive"
            } else {
                "There are no expenses to back up yet"
            }
        }
    }

    fun findDriveBackup(access: suspend () -> DriveAccess) = withDrive {
        withAccess(access) { token ->
            val found = driveBackup.find(token) ?: return@withAccess "There's no backup in Google Drive yet"
            uiState.value = uiState.value.copy(pendingRestore = PendingRestore(found, backups.expenseCount()))
            null
        }
    }

    fun confirmRestore() {
        val pending = uiState.value.pendingRestore ?: return
        uiState.value = uiState.value.copy(pendingRestore = null)
        withDrive {
            driveBackup.restore(pending.found)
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
        access: suspend () -> DriveAccess,
        action: suspend (token: String) -> String?
    ): String? = when (val granted = access()) {
        is DriveAccess.Granted -> action(granted.token)
        DriveAccess.Cancelled -> null
        DriveAccess.NeedsConsent -> "Allow access to Google Drive to continue."
        is DriveAccess.Unavailable -> granted.message
    }

    /** Runs one Drive action at a time and shows the message it ends with, if any. */
    private fun withDrive(action: suspend () -> String?) {
        if (uiState.value.isDriveWorking) return
        uiState.value = uiState.value.copy(isDriveWorking = true)
        viewModelScope.launch {
            val message = try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: GoogleDriveApis.DriveException) {
                when {
                    "accessNotConfigured" in error.message.orEmpty() ->
                        "The Google Drive API isn't turned on for this app in Google Cloud yet."
                    "storageQuotaExceeded" in error.message.orEmpty() -> "Your Google Drive is full."
                    error.status == 401 || error.status == 403 -> "Google Drive refused access. Try again."
                    else -> "Google Drive couldn't be reached (${error.status})."
                }
            } catch (error: BackupRepository.UnreadableBackupException) {
                error.message
            } catch (_: Exception) {
                "Google Drive couldn't be reached. Check your connection."
            }
            uiState.value = uiState.value.copy(isDriveWorking = false, message = message)
        }
    }
}
