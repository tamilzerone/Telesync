# TelePulse Release R8 / ProGuard Configuration for Google Play

# Preserve stack trace line numbers while hiding original source filenames
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# Keep Retrofit service interfaces and method signatures
-keep,allowobfuscation,allowshrinking interface retrofit2.Call
-keep,allowobfuscation,allowshrinking class retrofit2.Response
-keep,allowobfuscation,allowshrinking class kotlin.coroutines.Continuation
-keep class com.example.data.remote.TelegramApiService { *; }

# Keep Moshi @JsonClass generated adapters and models
-keepclassmembers class com.example.data.remote.** { *; }
-keepclassmembers class com.example.data.export.** { *; }
-keep class * extends com.squareup.moshi.JsonAdapter {
    public <init>(com.squareup.moshi.Moshi);
}

# Keep WorkManager CoroutineWorker subclasses instantiated via reflection
-keep class com.example.worker.TelegramReminderWorker { *; }
-keep class com.example.worker.ReportFollowUpWorker { *; }

# Keep Android AppWidget & internal widget action receivers
-keep class com.example.widget.TelePulseWidgetProvider { *; }
-keep class com.example.widget.TelePulseWidgetActionReceiver { *; }

# Keep Room database & entities
-keep class com.example.data.local.AppDatabase_Impl { *; }
-keep class * extends androidx.room.RoomDatabase

# OkHttp optional JVM TLS providers not bundled on Android runtime
-dontwarn org.bouncycastle.jsse.**
-dontwarn org.conscrypt.**
-dontwarn org.openjsse.**
