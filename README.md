# Finlog

A personal finance tracker built with Kotlin Multiplatform and Compose Multiplatform, targeting Android and iOS from a single shared codebase.

- **Package:** `dev.similin.finlog` · **App ID:** `dev.similin.finlog`

## What it does

- Log expenses manually or by scanning a receipt (on-device OCR via ML Kit on Android, Vision on iOS)
  - On Android, Take Photo uses the ML Kit document scanner. Google Play services downloads it on first use; without it, the regular camera opens instead
- Track spending by category and payment method, with monthly totals and insights
- Manage custom categories (name, icon, color) and payment methods
- Split expenses with other people, equally or by custom amounts, see who owes whom and settle a single bill or a whole balance. Totals count only your share
- Export all expenses as CSV
- Import a bank or credit card statement (PDF, locked ones included, or CSV; Android). It is read on the phone, checked against its own balances or totals, and compared with what is already logged, so only missing payments are added
- Google Drive backup and restore (Android), including receipt photos, into a private app folder in your own Drive
- Local-first — all data is stored on the device with SQLDelight; there's no backend, and the only network use is the optional Drive backup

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

## Building

```bash
./gradlew :composeApp:assembleDebug
```

For iOS, open `iosApp/iosApp.xcodeproj` in Xcode and run on a simulator or device.
