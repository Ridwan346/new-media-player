# Keep Room entities & constructors
-keep class com.vaultreel.app.data.local.db.** { *; }

# Keep Media3 custom DataSource and ExoPlayer reflections
-keep class com.vaultreel.app.media.** { *; }
-keep class androidx.media3.** { *; }

# Keep BiometricPrompt callbacks
-keepclassmembers class * extends androidx.biometric.BiometricPrompt$AuthenticationCallback {
    public *;
}

# Preserve line numbers for readable crash diagnostics without leaking sensitive strings
-keepattributes SourceFile,LineNumberTable
