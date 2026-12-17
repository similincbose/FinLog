package dev.similin.finlog.di

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import org.koin.dsl.module

/** The only networking in the app: Google Drive backup, when the user asks for it **/
val networkModule = module {

    single { Json { ignoreUnknownKeys = true } }

    single {
        HttpClient {
            expectSuccess = false

            install(ContentNegotiation) {
                json(get<Json>())
            }

            // Generous overall, since a receipt photo can take a while on mobile data
            install(HttpTimeout) {
                connectTimeoutMillis = 10_000
                socketTimeoutMillis = 30_000
                requestTimeoutMillis = 180_000
            }
        }
    }
}
