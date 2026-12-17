package dev.similin.finlog.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.models.CurrencyInfo
import dev.similin.finlog.ui.backup.DriveAuthorizer
import dev.similin.finlog.ui.backup.rememberDriveAuthorizer
import dev.similin.finlog.ui.components.FilterChip
import dev.similin.finlog.ui.components.ScreenTitle
import dev.similin.finlog.ui.components.SwitchIndicator
import dev.similin.finlog.ui.components.readableWidth
import dev.similin.finlog.ui.components.tabBarClearance
import dev.similin.finlog.ui.theme.Spacing
import dev.similin.finlog.utils.date.asRelativeLabel
import dev.similin.finlog.utils.date.asTimeOfDay
import kotlin.time.Instant
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onCategoriesClick: () -> Unit,
    onPaymentMethodsClick: () -> Unit,
    onPeopleClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState
    val drive = rememberDriveAuthorizer()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeMessage()
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        SettingsList(viewModel, state, drive, onCategoriesClick, onPaymentMethodsClick, onPeopleClick)
        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = tabBarClearance())
        )
    }

    state.pendingRestore?.let { pending ->
        RestoreDialog(pending, onConfirm = viewModel::confirmRestore, onDismiss = viewModel::cancelRestore)
    }
}

@Composable
private fun SettingsList(
    viewModel: SettingsViewModel,
    state: SettingsViewModel.SettingsUiState,
    drive: DriveAuthorizer,
    onCategoriesClick: () -> Unit,
    onPaymentMethodsClick: () -> Unit,
    onPeopleClick: () -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().statusBarsPadding().readableWidth(),
        contentPadding = PaddingValues(start = Spacing.md, end = Spacing.md, top = Spacing.md, bottom = tabBarClearance()),
        verticalArrangement = Arrangement.spacedBy(Spacing.lg)
    ) {
        item {
            ScreenTitle("Settings")
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(text = "Appearance", style = MaterialTheme.typography.labelLarge)
                val options = listOf(
                    AppPreference.THEME_SYSTEM to "System",
                    AppPreference.THEME_LIGHT to "Light",
                    AppPreference.THEME_DARK to "Dark"
                )
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    options.forEachIndexed { index, (mode, label) ->
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { viewModel.setThemeMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = options.size)
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }

        item {
            Column {
                Text(text = "Currency", style = MaterialTheme.typography.labelLarge)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                    items(CurrencyInfo.supported, key = { it.code }) { entry ->
                        FilterChip(
                            label = "${entry.symbol} ${entry.code}",
                            isSelected = state.currencyCode == entry.code,
                            onClick = { viewModel.setCurrencyCode(entry.code) }
                        )
                    }
                }
                Text(
                    text = "For new expenses. Home and Insights add up this currency only.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(text = "Manage", style = MaterialTheme.typography.labelLarge)
                SettingsRow(icon = Icons.Filled.Category, label = "Categories", onClick = onCategoriesClick)
                SettingsRow(icon = Icons.Filled.Payments, label = "Payment methods", onClick = onPaymentMethodsClick)
                SettingsRow(icon = Icons.Filled.Group, label = "People & splits", onClick = onPeopleClick)
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
                Text(text = "Data", style = MaterialTheme.typography.labelLarge)
                SettingsRow(
                    icon = Icons.Filled.FileDownload,
                    label = if (state.isExporting) "Exporting…" else "Export as CSV",
                    onClick = viewModel::exportCsv,
                    trailing = { if (state.isExporting) CircularProgressIndicator(modifier = Modifier.size(20.dp)) }
                )
            }
        }

        if (drive.isSupported) {
            item { DriveBackupSection(viewModel, state, drive) }
        }

        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = Spacing.xs),
                verticalArrangement = Arrangement.spacedBy(Spacing.xxs)
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(text = "Privacy", style = MaterialTheme.typography.labelLarge)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = state.shareUsageData,
                            role = Role.Switch,
                            onValueChange = viewModel::setShareUsageData
                        )
                        .padding(vertical = Spacing.xs),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(text = "Share usage data", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Helps improve FinLog with how you use it, and reports crashes and errors",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SwitchIndicator(checked = state.shareUsageData)
                }
                Text(
                    text = "Your expenses are stored on this device. There is no FinLog account or server." +
                        (if (drive.isSupported) " If you back up to Google Drive, the backup goes to your own Drive." else "") +
                        " Usage data, when on, goes to Google Firebase with an ID for this installation, not your name: " +
                        "the screens you open, what you do in them, your theme and currency, and roughly how many expenses " +
                        "you have. It never includes amounts, merchants, notes, people, receipts or statements.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
                Text(text = "About", style = MaterialTheme.typography.labelLarge)
                Text(
                    text = "FinLog 1.0.0",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DriveBackupSection(
    viewModel: SettingsViewModel,
    state: SettingsViewModel.SettingsUiState,
    drive: DriveAuthorizer
) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(text = "Google Drive backup", style = MaterialTheme.typography.labelLarge)
        Text(
            text = state.lastDriveBackup?.let { "Last backed up: ${it.asBackupLabel()}" } ?: "Not backed up yet",
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            text = "Saves your expenses, categories and receipt photos to a private folder in your Google Drive " +
                "that only FinLog can open.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SettingsRow(
            icon = Icons.Filled.CloudUpload,
            label = if (state.isDriveWorking) "Working…" else "Back up now",
            onClick = { viewModel.backUpToDrive { drive.authorize(interactive = true) } },
            enabled = !state.isDriveWorking,
            trailing = { if (state.isDriveWorking) CircularProgressIndicator(modifier = Modifier.size(20.dp)) }
        )
        SettingsRow(
            icon = Icons.Filled.CloudDownload,
            label = "Restore from Google Drive",
            onClick = { viewModel.findDriveBackup { drive.authorize(interactive = true) } },
            enabled = !state.isDriveWorking
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(
                    value = state.driveAutoBackup,
                    role = Role.Switch,
                    onValueChange = viewModel::setDriveAutoBackup
                )
                .padding(vertical = Spacing.xs),
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(text = "Back up daily", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = "Once a day when you open the app, after your first backup",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            SwitchIndicator(checked = state.driveAutoBackup)
        }
    }
}

@Composable
private fun RestoreDialog(
    pending: SettingsViewModel.PendingRestore,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val summary = pending.found.summary
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore from Google Drive?") },
        text = {
            Text(
                "Backup: ${expenseCount(summary.expenses)}, saved " +
                    "${Instant.fromEpochMilliseconds(summary.createdAtMillis).asBackupLabel()}.\n\n" +
                    "It replaces everything on this phone: ${expenseCount(pending.expensesOnPhone)}, plus categories, " +
                    "payment methods and receipt photos. This can't be undone."
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("Replace and restore", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

private fun expenseCount(count: Int): String = if (count == 1) "1 expense" else "$count expenses"

private fun Instant.asBackupLabel(): String {
    val local = toLocalDateTime(TimeZone.currentSystemDefault())
    return "${local.date.asRelativeLabel()}, ${local.time.asTimeOfDay()}"
}

/** A tappable settings entry - leading icon, label, and a trailing chevron unless a custom trailing slot is given. */
@Composable
private fun SettingsRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    trailing: @Composable (() -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = Spacing.xs),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        if (trailing != null) {
            trailing()
        } else {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
