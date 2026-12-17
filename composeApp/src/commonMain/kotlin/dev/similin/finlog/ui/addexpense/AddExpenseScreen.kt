package dev.similin.finlog.ui.addexpense

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import dev.similin.finlog.ui.components.ChoiceRow
import dev.similin.finlog.ui.components.DateField
import dev.similin.finlog.ui.components.MoneyInput
import dev.similin.finlog.ui.components.PrimaryButton
import dev.similin.finlog.ui.components.SplitSection
import dev.similin.finlog.ui.components.formContent
import dev.similin.finlog.ui.theme.Spacing

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddExpenseScreen(
    viewModel: AddExpenseViewModel,
    onSaved: (Long) -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.uiState

    LaunchedEffect(state.savedExpenseId) {
        state.savedExpenseId?.let(onSaved)
    }


    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text(if (state.isEditMode) "Edit Expense" else "Add Expense") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier.formContent(padding),
            verticalArrangement = Arrangement.spacedBy(Spacing.lg)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MoneyInput(
                    text = state.amountText,
                    onTextChange = viewModel::onAmountChange,
                    currencyCode = state.currencyCode
                )
                if (state.amountError != null) {
                    Text(
                        text = state.amountError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            ChoiceRow("Category", state.categories.map { it.id to it.name }, state.selectedCategoryId, viewModel::onCategorySelected)

            ChoiceRow("Payment method", state.paymentMethods.map { it.id to it.name }, state.selectedPaymentMethodId, viewModel::onPaymentMethodSelected)

            OutlinedTextField(
                value = state.merchant,
                onValueChange = viewModel::onMerchantChange,
                label = { Text("Merchant") },
                placeholder = { Text("Optional") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            DateField(state.date, viewModel::onDateChange) {
                Text(text = "Date", style = MaterialTheme.typography.labelLarge)
            }

            OutlinedTextField(
                value = state.notes,
                onValueChange = viewModel::onNotesChange,
                label = { Text("Notes") },
                placeholder = { Text("Optional") },
                modifier = Modifier.fillMaxWidth()
            )

            SplitSection(
                draft = state.split,
                amountText = state.amountText,
                currencyCode = state.currencyCode,
                error = state.splitError,
                onChange = viewModel::onSplitChange,
                onAddPerson = viewModel::addPerson
            )

            PrimaryButton(
                onClick = viewModel::save,
                enabled = !state.isSaving,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(if (state.isSaving) "Saving…" else "Save")
            }
        }
    }
}
