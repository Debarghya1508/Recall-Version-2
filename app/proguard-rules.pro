# Keep Room & Hilt & Kotlin Serialization symbols as needed
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Type-safe Compose Navigation kotlinx.serialization routes
-keep @kotlinx.serialization.Serializable class com.recall.app.core.ui.navigation.** { *; }
-keepclassmembers class com.recall.app.core.ui.navigation.** {
    *** Companion;
}

# Android Keystore & Biometric safety
-keepclassmembers class * extends androidx.biometric.BiometricPrompt$AuthenticationCallback { *; }
