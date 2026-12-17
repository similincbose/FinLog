package dev.similin.finlog.ui.statement

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

@Composable
actual fun rememberStatementFilePicker(onPicked: (PickedStatement?) -> Unit): StatementFilePicker = remember {
    object : StatementFilePicker {
        override val isSupported = false
        override fun pick() = Unit
    }
}
