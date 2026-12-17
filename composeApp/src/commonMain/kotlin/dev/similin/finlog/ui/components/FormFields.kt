package dev.similin.finlog.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asDayMonthYear
import dev.similin.finlog.utils.date.toEpochMillisUtc
import dev.similin.finlog.utils.date.toLocalDateFromEpochMillisUtc
import kotlinx.datetime.LocalDate

/** One choice from a row that scrolls sideways. Opens with the current choice in view. */
@Composable
fun ChoiceRow(label: String, choices: List<Pair<Long, String>>, selectedId: Long?, onSelect: (Long) -> Unit) {
    // One before it, to show that there are more on that side too
    val listState = rememberLazyListState(choices.indexOfFirst { it.first == selectedId }.minus(1).coerceAtLeast(0))
    Column {
        Text(text = label, style = MaterialTheme.typography.labelLarge)
        LazyRow(state = listState, horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
            items(choices, key = { it.first }, contentType = { "choice" }) { (id, name) ->
                FilterChip(label = name, isSelected = id == selectedId, onClick = { onSelect(id) })
            }
        }
    }
}

/** A date with the calendar it opens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateField(date: LocalDate, onDateChange: (LocalDate) -> Unit, label: @Composable () -> Unit) {
    var showsPicker by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        label()
        // Moved by the button's own side padding, so the date ends where the fields do
        TextButton(onClick = { showsPicker = true }, modifier = Modifier.offset(x = 12.dp)) {
            Icon(Icons.Filled.CalendarMonth, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Spacing.xs))
            Text(text = date.asDayMonthYear())
        }
    }

    if (showsPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = date.toEpochMillisUtc())
        DatePickerDialog(
            onDismissRequest = { showsPicker = false },
            confirmButton = {
                TextButton(onClick = {
                    pickerState.selectedDateMillis?.let { onDateChange(it.toLocalDateFromEpochMillisUtc()) }
                    showsPicker = false
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { showsPicker = false }) { Text("Cancel") } }
        ) {
            DatePicker(
                state = pickerState,
                colors = DatePickerDefaults.colors(
                    selectedDayContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedDayContentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedYearContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedYearContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                )
            )
        }
    }
}
