# Third-Party Software & On-Device Model Licenses — Recall

> **App Version:** `1.1.0` (`versionCode = 1` baseline extended with Power Pack)  
> **Source of Truth:** Extracted from `:app:dependencies --configuration releaseRuntimeClasspath` and bundled assets in `core/ai/src/main/assets/`.  
> **In-App Display:** Bundled offline in [open_source_licenses.txt](app/src/main/assets/open_source_licenses.txt) and rendered on Screen 17 (`HelpAboutLicensesScreen`).

---

## 1. Bundled On-Device Machine Learning Assets

| Asset / Engine | Origin / Artifact | License | Commercial Redistribution Notes |
| :--- | :--- | :--- | :--- |
| **all-MiniLM-L6-v2 (INT8 quantized)** | `sentence-transformers/all-MiniLM-L6-v2` + `vocab.txt` (`core/ai/src/main/assets/`) | **Apache License 2.0** | Permissive; Apache 2.0 notice included in Screen 17 & assets |
| **LiteRT Runtime** | `com.google.ai.edge.litert:litert:1.4.2`, `litert-api:1.4.2` | **Apache License 2.0** | Permissive |
| **ML Kit Text Recognition v2 (Bundled Latin & Devanagari)** | `com.google.mlkit:text-recognition:16.0.1`, `text-recognition-devanagari:16.0.1` | **Google ML Kit Terms of Service** (`https://developers.google.com/ml-kit/terms`) | Bundled on-device recognition; attribution & terms referenced in Screen 17 & Privacy Policy |
| **ML Kit Vision (Bundled Image Labeling & Barcode/QR)** | `com.google.mlkit:image-labeling:17.0.9`, `com.google.mlkit:barcode-scanning:17.3.0` | **Google ML Kit Terms of Service** (`https://developers.google.com/ml-kit/terms`) | Bundled on-device visual tags & QR/UPI/Wi-Fi payload decoding |

---

## 2. Core Application Libraries (Verified `releaseRuntimeClasspath`)

| Category | Key Coordinates | License |
| :--- | :--- | :--- |
| **Kotlin & JetBrains** | `kotlin-stdlib:2.2.20`, `kotlinx-coroutines-android:1.10.2`, `kotlinx-serialization-json:1.9.0`, `atomicfu:0.28.0` | **Apache License 2.0** |
| **Jetpack Compose & Material 3** | `compose-bom:2026.06.01`, `ui:1.11.4`, `foundation:1.11.4`, `material3:1.4.0`, `material-icons-extended:1.7.8`, `navigation-compose:2.9.8` | **Apache License 2.0** |
| **AndroidX Core, Lifecycle, Storage & Security** | `core-ktx:1.18.0`, `core-splashscreen:1.2.0`, `activity-compose:1.12.4`, `lifecycle-process:2.10.0`, `room-ktx:2.8.5`, `sqlite-framework:2.6.2`, `datastore-preferences:1.3.0`, `work-runtime-ktx:2.12.0`, `biometric:1.4.0`, `exifinterface:1.4.1`, `profileinstaller:1.4.1`, `window:1.5.0` | **Apache License 2.0** |
| **Dependency Injection** | `com.google.dagger:hilt-android:2.58`, `androidx.hilt:hilt-navigation-compose:1.3.0`, `androidx.hilt:hilt-work:1.3.0` | **Apache License 2.0** |
| **Image Loading (Offline Only)** | `io.coil-kt.coil3:coil-compose:3.3.0`, `com.squareup.okio:okio:3.17.0` (`coil-network-*` explicitly omitted) | **Apache License 2.0** |
| **Transitive ML Kit Common Metadata** | `play-services-mlkit-text-recognition:19.0.1`, `play-services-mlkit-barcode-scanning:18.3.1`, `vision-internal-vkp:18.2.3`, `play-services-base:18.5.0`, `transport-runtime:2.2.6`, `firebase-encoders:16.1.0`, `firebase-components:16.1.0` | **Google APIs / Apache License 2.0** |

---

## 3. Excluded Libraries (Not Shipped in v1.0.0)
- `coil-network-okhttp` / `okhttp` / `retrofit` / `ktor` (zero network core)
- `androidx.security:security-crypto` (deprecated; replaced by Android Keystore AES-GCM + DataStore)
- ObjectBox (excluded in `ADR-003`; Room + SQLite `@Fts4` + Int8 vector blobs used instead)
