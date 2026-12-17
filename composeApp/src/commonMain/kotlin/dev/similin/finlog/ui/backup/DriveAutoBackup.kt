package dev.similin.finlog.ui.backup

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Events
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import dev.similin.finlog.data.backup.DriveBackup
import kotlinx.coroutines.CancellationException
import org.koin.compose.koinInject

/**
 * The daily Drive backup, run once when the app opens. It only uses access
 * granted earlier, never shows a sign-in, and fails quietly: the next launch
 * tries again, and Settings shows when the last backup was.
 */
@Composable
fun DriveAutoBackup(onBackedUp: () -> Unit) {
    val authorizer = rememberDriveAuthorizer()
    val driveBackup = koinInject<DriveBackup>()
    val analytics = koinInject<Analytics>()
    LaunchedEffect(Unit) {
        if (!authorizer.isSupported || !driveBackup.isAutoBackupDue) return@LaunchedEffect
        val access = authorizer.authorize(interactive = false)
        analytics.logDriveAccess(Events.DRIVE_BACKUP, access, Sources.AUTOMATIC)
        if (access !is DriveAccess.Granted) return@LaunchedEffect
        try {
            val isSaved = driveBackup.backUp(access.token)
            analytics.log(Events.DRIVE_BACKUP, Params.RESULT to if (isSaved) Results.DONE else Results.EMPTY, Params.SOURCE to Sources.AUTOMATIC)
            if (isSaved) onBackedUp()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            analytics.logDriveError(Events.DRIVE_BACKUP, error, Sources.AUTOMATIC)
            // Offline or Drive unavailable: the next launch, or Back up now, will cover it
        }
    }
}
