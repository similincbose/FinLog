# Koin, Ktor, kotlinx.serialization, SQLDelight and Firebase ship their own rules.
# Only what they can't know about goes here.

# Keeps crash reports readable once Crashlytics has the mapping file
-keepattributes SourceFile,LineNumberTable

# ML Kit finds its parts at runtime through a component registry R8 can't see into
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_** { *; }

# PDFBox picks how to open a locked statement by class name and constructor
-keep class com.tom_roush.pdfbox.pdmodel.encryption.** { *; }
# BouncyCastle loads its ciphers by name
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
# Optional JPEG 2000 support for images in PDFs, which FinLog doesn't read
-dontwarn com.gemalto.jp2.**
# Optional logging for Ktor
-dontwarn org.slf4j.impl.StaticLoggerBinder
