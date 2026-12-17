package dev.similin.finlog.ui.backup

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.Params
import dev.similin.finlog.analytics.Results
import dev.similin.finlog.analytics.Sources
import dev.similin.finlog.analytics.log
import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.GoogleDriveApis
import kotlinx.io.IOException

/** Why a Drive backup or restore ([event]), started from [source], got no access. */
fun Analytics.logDriveAccess(event: String, access: DriveAccess, source: String) {
    val result = when (access) {
        is DriveAccess.Granted -> return
        DriveAccess.Cancelled -> Results.SIGN_IN_CANCELLED
        DriveAccess.NeedsConsent -> Results.NO_CONSENT
        is DriveAccess.Unavailable -> Results.SIGN_IN_UNAVAILABLE
    }
    val unavailable = access as? DriveAccess.Unavailable
    log(event, Params.RESULT to result, Params.SOURCE to source, Params.CODE to unavailable?.code?.toString())
    unavailable?.cause?.let { recordError(Sources.DRIVE_SIGN_IN, it) }
}

/** What stopped a Drive backup or restore ([event]) once it had access. Being offline isn't a bug, so it's only counted. */
fun Analytics.logDriveError(event: String, error: Exception, source: String) {
    val result = when (error) {
        is GoogleDriveApis.DriveException -> Results.DRIVE_ERROR
        is BackupRepository.UnreadableBackupException -> Results.UNREADABLE
        is IOException -> Results.UNREACHABLE
        else -> Results.FAILED
    }
    log(
        event,
        Params.RESULT to result, Params.SOURCE to source,
        Params.STATUS to (error as? GoogleDriveApis.DriveException)?.status?.toString()
    )
    if (result != Results.UNREACHABLE) recordError(Sources.BACKUP, error)
}
