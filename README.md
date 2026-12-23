# Finlog

A personal finance tracker built with Kotlin Multiplatform and Compose Multiplatform, targeting Android and iOS from a single shared codebase.

- **Package:** `dev.similin.finlog` · **App ID:** `dev.similin.finlog`

**Download:** the signed Android APK is on the [releases page](https://github.com/similincbose/FinLog/releases/latest) (Android 7.0 or newer, ARM phones).

## Screenshots

| Home | Transactions | Insights |
| :---: | :---: | :---: |
| <img src="docs/screenshots/home.png" alt="Home" width="250"> | <img src="docs/screenshots/transactions.png" alt="Transactions" width="250"> | <img src="docs/screenshots/insights.png" alt="Insights" width="250"> |

| Expense with receipt items | Splits and balances | Dark theme |
| :---: | :---: | :---: |
| <img src="docs/screenshots/expense-detail.png" alt="Expense with receipt items" width="250"> | <img src="docs/screenshots/people.png" alt="Splits and balances" width="250"> | <img src="docs/screenshots/home-dark.png" alt="Dark theme" width="250"> |

The data shown is made up.

## What it does

- Log expenses manually or by scanning a receipt (on-device OCR via ML Kit on Android, Vision on iOS)
  - On Android, Take Photo uses the ML Kit document scanner. Google Play services downloads it on first use; without it, the regular camera opens instead
- Track spending by category and payment method, with monthly totals and insights
- Manage custom categories (name, icon, color) and payment methods
- Split expenses with other people, equally or by custom amounts, see who owes whom and settle a single bill or a whole balance. Totals count only your share
- Each expense keeps the currency it was paid in. Totals and insights count the currency chosen in Settings
- Export all expenses as CSV
- Import a bank or credit card statement (PDF, locked ones included, or CSV; Android). It is read on the phone, checked against its own balances or totals, and compared with what is already logged, so only missing payments are added
- Google Drive backup and restore (Android), including receipt photos, into a private app folder in your own Drive
- Local-first — all expenses are stored on the device with SQLDelight; there's no backend. The network is used only for the optional Drive backup, and for usage data and crash reports, which **Settings → Privacy → Share usage data** turns off. Android's own cloud backup is switched off for the app; setting up a new phone from the old one still copies the expenses across

## Structure

- `composeApp/` — shared Kotlin/Compose code (`commonMain`), plus Android (`androidMain`) and iOS (`iosMain`) platform-specific implementations
- `iosApp/` — the Xcode project that hosts the iOS app

## Google Drive backup setup

Needs no key, only an Android OAuth client in a Google Cloud project:

1. Turn on the **Google Drive API**.
2. Set up the **OAuth consent screen**: External, with yourself as a test user.
3. Add the scope `.../auth/drive.appdata`.
4. Create an **OAuth client ID** of type Android, with package `dev.similin.finlog` and the SHA-1 of each signing key you install with (debug and release).

Until then, Google asks for an account every time, and Back up now then says that FinLog isn't registered with Google.

## Usage data and crash reports

Firebase Analytics and Crashlytics, on both platforms. The Firebase project's files are `composeApp/google-services.json` and `iosApp/iosApp/GoogleService-Info.plist`.

- Every event, parameter and user property is named in `analytics/Events.kt`. Never log amounts or anything the user wrote, scanned or imported: only counts and yes/no facts.
- Debug builds send events, marked `build = debug`, but no crash reports.
- To watch events from an Android phone live in Firebase's DebugView:

```bash
adb shell setprop debug.firebase.analytics.app dev.similin.finlog
```

## Building

```bash
./gradlew :composeApp:assembleDebug
```

For a signed release APK, run `scripts/create-release-key.sh` once. It makes the key and puts its path and password in `local.properties`, where an existing key (alias `finlog`) can be named instead. Keep a copy of the key and password somewhere safe: without them, installed apps can't be updated.

```properties
RELEASE_STORE_FILE=/path/to/finlog-release.jks
RELEASE_STORE_PASSWORD=...
```

```bash
./gradlew :composeApp:assembleRelease
```

Release builds are shrunk with R8 (rules in `composeApp/proguard-rules.pro`) and run on ARM phones only. `assembleRelease` also uploads the mapping file to Crashlytics, which makes release crash reports readable.

For iOS, open `iosApp/iosApp.xcodeproj` in Xcode and run on a simulator or device.

## License

Copyright 2026 Similin C Bose

Licensed under the [Apache License 2.0](LICENSE). Third-party libraries and services the app uses keep their own licenses and terms.
