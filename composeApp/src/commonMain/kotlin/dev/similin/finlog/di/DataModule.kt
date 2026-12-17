package dev.similin.finlog.di

import dev.similin.finlog.data.backup.BackupRepository
import dev.similin.finlog.data.backup.DriveBackup
import dev.similin.finlog.data.backup.GoogleDriveApis
import dev.similin.finlog.data.local.preference.AppPreference
import dev.similin.finlog.data.repo.CategoryRepository
import dev.similin.finlog.data.repo.ExpenseRepository
import dev.similin.finlog.data.repo.PaymentMethodRepository
import dev.similin.finlog.data.repo.PeopleRepository
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.utils.receipt.PendingReceiptHolder
import dev.similin.finlog.utils.statement.StatementReader
import org.koin.dsl.module

/** Provides preferences, the database and the repositories built on top of it **/
val dataModule = module {

    single { AppPreference(settings = get()) }

    single { FinlogDatabase(driver = get()) }

    single { CategoryRepository(database = get()) }

    single { PaymentMethodRepository(database = get()) }

    single { ExpenseRepository(database = get(), photos = get()) }

    single { PeopleRepository(database = get()) }

    single { PendingReceiptHolder() }

    single { StatementReader(pdfReader = get()) }

    single { BackupRepository(database = get(), prefs = get(), photos = get(), json = get()) }

    single { GoogleDriveApis(client = get()) }

    single { DriveBackup(backups = get(), photos = get(), drive = get(), prefs = get()) }
}
