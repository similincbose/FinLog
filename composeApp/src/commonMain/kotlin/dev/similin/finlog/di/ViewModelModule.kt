package dev.similin.finlog.di

import dev.similin.finlog.ui.addexpense.AddExpenseViewModel
import dev.similin.finlog.ui.categoryeditor.CategoryEditorViewModel
import dev.similin.finlog.ui.expensedetail.ExpenseDetailViewModel
import dev.similin.finlog.ui.home.HomeViewModel
import dev.similin.finlog.ui.insights.InsightsViewModel
import dev.similin.finlog.ui.managecategories.ManageCategoriesViewModel
import dev.similin.finlog.ui.managepaymentmethods.ManagePaymentMethodsViewModel
import dev.similin.finlog.ui.people.PeopleViewModel
import dev.similin.finlog.ui.receiptreview.ReceiptReviewViewModel
import dev.similin.finlog.ui.receiptscan.ScanReceiptViewModel
import dev.similin.finlog.ui.settings.SettingsViewModel
import dev.similin.finlog.ui.statement.ImportStatementViewModel
import dev.similin.finlog.ui.transactions.TransactionsViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val viewModelModule = module {
    viewModelOf(::HomeViewModel)
    viewModelOf(::TransactionsViewModel)
    viewModel { InsightsViewModel(get(), get(), get(), analytics = get()) }
    viewModelOf(::SettingsViewModel)
    viewModelOf(::ScanReceiptViewModel)
    viewModelOf(::ReceiptReviewViewModel)
    viewModelOf(::ManageCategoriesViewModel)
    viewModelOf(::ManagePaymentMethodsViewModel)
    viewModelOf(::PeopleViewModel)

    // Take a runtime id (an existing expense to load, or null for a fresh one),
    // so viewModelOf's constructor-reflection can't wire them automatically.
    viewModel { params -> AddExpenseViewModel(params.getOrNull(), get(), get(), get(), get(), get(), analytics = get()) }
    viewModel { params -> ExpenseDetailViewModel(params.get(), get(), get(), analytics = get()) }
    viewModel { ImportStatementViewModel(get(), get(), get(), get(), get(), get(), analytics = get()) }
    viewModel { params -> CategoryEditorViewModel(params.getOrNull(), get(), analytics = get()) }
}
