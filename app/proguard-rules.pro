# Keep Room & Hilt & Kotlin Serialization symbols as needed
-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

# Type-safe Compose Navigation kotlinx.serialization routes
-keep @kotlinx.serialization.Serializable class com.recall.app.core.ui.navigation.** { *; }
-keepclassmembers class com.recall.app.core.ui.navigation.** {
    *** Companion;
}

# Android Keystore & Biometric safety
-keepclassmembers class * extends androidx.biometric.BiometricPrompt$AuthenticationCallback { *; }

# On-device AI engines (LiteRT & ML Kit vision/OCR/barcode JNI classes)
-keep class com.google.ai.edge.litert.** { *; }
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.libraries.barhopper.** { *; }
