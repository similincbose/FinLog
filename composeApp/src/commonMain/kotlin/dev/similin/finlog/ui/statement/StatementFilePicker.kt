package dev.similin.finlog.ui.statement

import androidx.compose.runtime.Composable

interface StatementFilePicker {
    val isSupported: Boolean
    fun pick()
}

class PickedStatement(val name: String, val bytes: ByteArray)

/** The system's file picker. [onPicked] gets null when the file couldn't be read. Not built for iOS yet. */
@Composable
expect fun rememberStatementFilePicker(onPicked: (PickedStatement?) -> Unit): StatementFilePicker
