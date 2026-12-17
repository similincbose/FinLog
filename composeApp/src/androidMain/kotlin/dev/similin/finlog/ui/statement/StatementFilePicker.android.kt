package dev.similin.finlog.ui.statement

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Years of statements stay far below this; anything bigger was picked by mistake. */
private const val MAX_BYTES = 25 * 1024 * 1024

@Composable
actual fun rememberStatementFilePicker(onPicked: (PickedStatement?) -> Unit): StatementFilePicker {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentOnPicked by rememberUpdatedState(onPicked)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch { currentOnPicked(withContext(Dispatchers.IO) { read(context, uri) }) }
    }
    return remember(launcher) {
        object : StatementFilePicker {
            override val isSupported = true
            // Phones label CSV files in many ways, so the content is checked after picking
            override fun pick() = launcher.launch(arrayOf("application/pdf", "text/*", "application/csv", "application/vnd.ms-excel", "application/octet-stream"))
        }
    }
}

private fun read(context: Context, uri: Uri): PickedStatement? = runCatching {
    val (name, size) = context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val nameColumn = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeColumn = cursor.getColumnIndex(OpenableColumns.SIZE)
        (if (nameColumn >= 0) cursor.getString(nameColumn) else null) to (if (sizeColumn >= 0) cursor.getLong(sizeColumn) else 0L)
    } ?: (null to 0L)
    if (size > MAX_BYTES) return null
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return null
    PickedStatement(name ?: "Statement", bytes)
}.getOrNull()
