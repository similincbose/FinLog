package dev.similin.finlog.di

import dev.similin.finlog.analytics.Analytics
import dev.similin.finlog.analytics.FirebaseAnalyticsClient
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver
import com.russhwolf.settings.Settings
import com.russhwolf.settings.SharedPreferencesSettings
import dev.similin.finlog.data.backup.ReceiptPhotos
import dev.similin.finlog.database.FinlogDatabase
import dev.similin.finlog.utils.image.AndroidImagePicker
import dev.similin.finlog.utils.image.ImagePicker
import dev.similin.finlog.utils.receipt.AndroidTextRecognizer
import dev.similin.finlog.utils.receipt.ReceiptTextRecognizer
import dev.similin.finlog.utils.share.AndroidShareService
import dev.similin.finlog.utils.share.ShareService
import dev.similin.finlog.utils.statement.AndroidStatementPdfReader
import dev.similin.finlog.utils.statement.StatementPdfReader
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.Module
import org.koin.dsl.module
import java.io.File

actual val platformModule: Module = module {

    single<Settings> {
        SharedPreferencesSettings(
            androidContext().getSharedPreferences("finlog_prefs", android.content.Context.MODE_PRIVATE)
        )
    }

    single<Analytics> { FirebaseAnalyticsClient(androidContext()) }

    single<SqlDriver> {
        AndroidSqliteDriver(FinlogDatabase.Schema, androidContext(), "finlog.db")
    }

    // The folder AndroidImagePicker saves into
    single { ReceiptPhotos(directory = File(androidContext().filesDir, "receipts").path) }

    single { AndroidImagePicker(context = androidContext()) }

    single<ImagePicker> { get<AndroidImagePicker>() }

    single<ReceiptTextRecognizer> { AndroidTextRecognizer() }

    single<StatementPdfReader> { AndroidStatementPdfReader(context = androidContext()) }

    single<ShareService> { AndroidShareService(context = androidContext()) }
}
