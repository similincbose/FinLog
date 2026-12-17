import java.util.Properties
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.multiplatform")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("app.cash.sqldelight")
    // Reads google-services.json; Crashlytics makes release crashes readable
    id("com.google.gms.google-services")
    id("com.google.firebase.crashlytics")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) file.inputStream().use { load(it) }
}

// The release signing key, kept outside the repository. Without it, release builds come out unsigned.
fun signingValue(name: String): String? =
    (localProperties.getProperty(name) ?: providers.gradleProperty(name).orNull)?.takeIf { it.isNotBlank() }
val releaseStoreFile = signingValue("RELEASE_STORE_FILE")
val releaseStorePassword = signingValue("RELEASE_STORE_PASSWORD")

/** Versions are declared inline, as in the rest of our projects **/
val koinVersion = "4.2.2"
val ktorVersion = "3.5.2"
val serializationVersion = "1.11.0"
val coroutinesVersion = "1.11.0"
val settingsVersion = "1.3.0"
val navigationVersion = "2.9.2"
val lifecycleVersion = "2.11.0"
val dateTimeVersion = "0.8.0"
val sqlDelightVersion = "2.1.0"

kotlin {
    androidTarget {
        @OptIn(ExperimentalKotlinGradlePluginApi::class)
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // No iosX64: Compose Multiplatform 1.12 dropped the Intel simulator target.
    // iosArm64 is the device, iosSimulatorArm64 the Apple Silicon simulator.
    listOf(iosArm64(), iosSimulatorArm64()).forEach { iosTarget ->
        iosTarget.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            // SQLDelight's native-driver links against the system sqlite3 C API;
            // the static framework doesn't pull it in on its own.
            linkerOpts.add("-lsqlite3")
        }
    }

    sourceSets {
        commonMain.dependencies {
            implementation(compose.runtime)
            implementation(compose.foundation)
            implementation(compose.material3)
            implementation(compose.ui)
            implementation(compose.components.resources)
            implementation(compose.materialIconsExtended)

            // Navigation & ViewModel
            implementation("org.jetbrains.androidx.navigation:navigation-compose:$navigationVersion")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-viewmodel-compose:$lifecycleVersion")
            implementation("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:$lifecycleVersion")

            // Koin - dependency injection
            implementation("io.insert-koin:koin-core:$koinVersion")
            implementation("io.insert-koin:koin-compose:$koinVersion")
            implementation("io.insert-koin:koin-compose-viewmodel:$koinVersion")

            // Ktor & serialization - Google Drive backup
            implementation("io.ktor:ktor-client-core:$ktorVersion")
            implementation("io.ktor:ktor-client-content-negotiation:$ktorVersion")
            implementation("io.ktor:ktor-serialization-kotlinx-json:$ktorVersion")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:$serializationVersion")

            // Coroutine
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:$coroutinesVersion")

            // Date & time
            implementation("org.jetbrains.kotlinx:kotlinx-datetime:$dateTimeVersion")

            // Multiplatform Settings - shared preference
            implementation("com.russhwolf:multiplatform-settings:$settingsVersion")
            implementation("com.russhwolf:multiplatform-settings-no-arg:$settingsVersion")

            // SQLDelight - local database
            implementation("app.cash.sqldelight:runtime:$sqlDelightVersion")
            implementation("app.cash.sqldelight:coroutines-extensions:$sqlDelightVersion")
        }

        androidMain.dependencies {
            implementation(compose.preview)
            implementation("androidx.activity:activity-compose:1.13.0")
            implementation("androidx.core:core-ktx:1.17.0")
            implementation("io.insert-koin:koin-android:$koinVersion")
            implementation("io.ktor:ktor-client-okhttp:$ktorVersion")
            implementation("app.cash.sqldelight:android-driver:$sqlDelightVersion")

            // Google Drive backup: Google sign-in and the drive.appdata permission
            implementation("com.google.android.gms:play-services-auth:22.0.0")

            // Usage analytics and crash reports (iOS gets them through Swift Package Manager)
            implementation(project.dependencies.platform("com.google.firebase:firebase-bom:35.3.0"))
            implementation("com.google.firebase:firebase-analytics")
            implementation("com.google.firebase:firebase-crashlytics")

            // On-device text recognition for receipt scanning - standalone model
            implementation("com.google.mlkit:text-recognition:16.0.1")
            // Reads which way up a receipt photo was taken
            implementation("androidx.exifinterface:exifinterface:1.4.1")
            // Reads the text of bank statement PDFs, locked ones included
            implementation("com.tom-roush:pdfbox-android:2.0.27.0")
            // Crops and flattens receipts while they're photographed. The scanner UI
            // lives in Google Play services, which fetches it on first use
            implementation("com.google.android.gms:play-services-mlkit-document-scanner:16.0.0")
        }

        iosMain.dependencies {
            implementation("io.ktor:ktor-client-darwin:$ktorVersion")
            implementation("app.cash.sqldelight:native-driver:$sqlDelightVersion")
        }

        commonTest.dependencies {
            implementation(kotlin("test"))
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:$coroutinesVersion")
            implementation("io.ktor:ktor-client-mock:$ktorVersion")
            implementation("com.russhwolf:multiplatform-settings-test:$settingsVersion")
        }

        // Backup tests run against a real SQLite database through the JVM
        // driver, which only the Android unit-test source set can load.
        val androidUnitTest by getting {
            dependencies {
                implementation("app.cash.sqldelight:sqlite-driver:$sqlDelightVersion")
                // Lets the PDF reader run in a unit test with a real Android behind it
                implementation("org.robolectric:robolectric:4.16")
                implementation("androidx.test:core:1.7.0")
            }
        }
    }
}

sqldelight {
    databases {
        create("FinlogDatabase") {
            packageName.set("dev.similin.finlog.database")
        }
    }
}

android {
    // Follows the Kotlin source package, not the applicationId. The two are
    // independent, and renaming the source package is a separate change.
    namespace = "dev.similin.finlog"
    compileSdk = 37
    compileSdkMinor = 1

    defaultConfig {
        applicationId = "dev.similin.finlog"
        minSdk = 24
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    sourceSets["main"].manifest.srcFile("src/androidMain/AndroidManifest.xml")
    sourceSets["main"].res.srcDirs("src/androidMain/res")

    buildFeatures {
        buildConfig = true
    }
    signingConfigs {
        if (releaseStoreFile != null && releaseStorePassword != null) {
            create("release") {
                storeFile = file(releaseStoreFile)
                storePassword = releaseStorePassword
                keyAlias = "finlog"
                // keytool's default key store format uses one password for both
                keyPassword = releaseStorePassword
            }
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // Phones are ARM. The x86 copies of the text recognizer are only for emulators, which run debug builds
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        // Robolectric and plain tests each load the SQLite driver their own way, and break each other in one process
        unitTests.all { it.setForkEvery(1) }
    }
    packaging {
        resources {
            excludes += setOf(
                "META-INF/LICENSE.md",
                "META-INF/LICENSE",
                "META-INF/LICENSE.txt",
                "META-INF/NOTICE",
                "META-INF/NOTICE.txt",
                "META-INF/DEPENDENCIES",
                // Tables for post-quantum ciphers, which no bank statement uses
                "org/bouncycastle/pqc/**"
            )
        }
    }
    dependencies {
        debugImplementation(compose.uiTooling)
    }
}
