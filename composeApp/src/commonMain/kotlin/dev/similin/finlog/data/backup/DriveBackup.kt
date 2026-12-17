package dev.similin.finlog.data.backup

import dev.similin.finlog.data.local.preference.AppPreference
import io.ktor.http.ContentType
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

/** Backs expenses and receipt photos up to, and restores them from, the app's folder in Google Drive. */
class DriveBackup(
    private val backups: BackupRepository,
    private val photos: ReceiptPhotos,
    private val drive: GoogleDriveApis,
    private val prefs: AppPreference,
    private val clock: Clock = Clock.System,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {

    companion object {
        const val FILE_NAME = "finlog-backup.json"
        private val AUTO_EVERY = 24.hours
    }

    /** A backup found in Drive, read and checked, waiting for the user to confirm the restore. */
    class Found(val summary: BackupSummary, internal val text: String, internal val token: String)

    /** Keeps the daily backup, Back up now and a restore from overlapping. */
    private val oneAtATime = Mutex()

    val lastBackupAt: Instant?
        get() = prefs.lastDriveBackupMillis.takeIf { it > 0 }?.let(Instant::fromEpochMilliseconds)

    /** Whether the daily backup should run now. */
    val isAutoBackupDue: Boolean
        get() = prefs.driveAutoBackup && (lastBackupAt?.let { clock.now() - it >= AUTO_EVERY } ?: true)

    /** False, leaving Drive alone, when there are no expenses: an empty phone must not replace a real backup. */
    suspend fun backUp(token: String): Boolean = oneAtATime.withLock {
        withContext(dispatcher) {
            if (backups.expenseCount() == 0) return@withContext false
            val export = backups.export()
            val remote = drive.listFiles(token)
            val remoteNames = remote.map { it.name }.toSet()

            // Photos never change once taken, so each is sent once. They go before the
            // backup file, which therefore never mentions a photo that isn't there yet.
            for ((name, path) in export.photos) {
                // Its expense may have been deleted since the export; a restore copes with a missing photo
                if (!photos.exists(path)) continue
                if (name !in remoteNames) drive.upload(token, null, name, ContentType.Image.JPEG, photos.read(path))
            }
            drive.upload(
                token = token,
                existingId = remote.firstOrNull { it.name == FILE_NAME }?.id,
                name = FILE_NAME,
                type = ContentType.Application.Json,
                content = export.text.encodeToByteArray()
            )
            prefs.lastDriveBackupMillis = clock.now().toEpochMilliseconds()

            // Tidying only: the backup is already complete, so a failure here can wait for the next one
            runCatching {
                remote.filter { it.name != FILE_NAME && it.name !in export.photos }.forEach { drive.delete(token, it.id) }
            }
            true
        }
    }

    /** The backup in Drive, or null when there isn't one yet. Throws when it can't be read. */
    suspend fun find(token: String): Found? = withContext(dispatcher) {
        val file = drive.listFiles(token).firstOrNull { it.name == FILE_NAME } ?: return@withContext null
        val text = drive.download(token, file.id).decodeToString()
        Found(backups.summary(text), text, token)
    }

    suspend fun restore(found: Found) = oneAtATime.withLock {
        withContext(dispatcher) {
            val idByName = drive.listFiles(found.token).associate { it.name to it.id }
            backups.restore(found.text) { name -> idByName[name]?.let { drive.download(found.token, it) } }
        }
    }
}
