# Google Play & Commercial Compliance — Recall

> **Target Platform:** Google Play Store (Commercial Release)  
> **ADRs:** [DECISIONS.md](DECISIONS.md) (`ADR-001`, `ADR-002`, `ADR-005`, `ADR-006`, `ADR-009`, `ADR-010`)

---

## 1. Verified Policy & Platform Requirements (2026)

| Requirement | Policy / Rule | Recall Compliance Plan |
| :--- | :--- | :--- |
| **Target API Level** | Starting **August 31, 2026**, all new apps & updates must target **Android 16 (API 36)** or higher. | `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`. |
| **16 KB Memory Page Size** | Apps targeting API 35+ with 64-bit native `.so` libraries must support 16 KB ELF alignment (enforced on Play updates starting **Feb 1, 2027**). | Use AGP `8.7+`, NDK `r28+` (if native code used), LiteRT `2.3.2` (not legacy TFLite), updated ML Kit v2; verify every `.so` in AAB via `readelf -l` (`p_align = 0x4000`). |
| **Photo & Video Permissions** | `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO` banned unless core use case is gallery/backup/file-manager & Play Console declaration is approved. | **Omit `READ_MEDIA_IMAGES` & `READ_MEDIA_VISUAL_USER_SELECTED` in v1.0.** Use permissionless Android Photo Picker (`PickMultipleVisualMedia`) + Share Intent (`ADR-002`). |
| **Scoped Storage & Media Deletion** | Apps cannot silently delete user gallery media on Android 11+. | Use `MediaStore.createDeleteRequest()` system consent dialog when user requests gallery deletion in Recall Clean. |
| **Notification Permission** | `POST_NOTIFICATIONS` requires runtime grant on Android 13+ (API 33+). | Requested contextually when user confirms their first reminder in Recall Remind; graceful in-app reminder list if denied. |
| **Exact Alarm Restrictions** | `USE_EXACT_ALARM` restricted strictly to Alarm/Clock/Calendar core apps; causes Play rejection otherwise. `SCHEDULE_EXACT_ALARM` is denied by default on API 33+. | **Never declare `USE_EXACT_ALARM`.** Default to WorkManager / inexact `AlarmManager`. Only offer optional `SCHEDULE_EXACT_ALARM` opt-in with graceful fallback (`ADR-010`). |
| **App Bundle & Signing** | Google Play mandates **Android App Bundle (`.aab`)** and **Play App Signing** for new apps. | Generate signed `.aab` in Phase 14; keep keystore offline/CI-secured; enable ABI splits for lean <60 MB downloads. |
| **Privacy Policy & Data Safety** | Play Store requires a public Privacy Policy URL and accurate Data Safety form for all apps, even offline ones. | Publish static Privacy Policy page for Recall stating zero data collection, zero sharing, and 100% on-device processing. |

---

## 2. Google Play Data Safety Declaration Draft (v1.0)

Because Recall omits `INTERNET` permission and processes 100% of data on-device:
- **Does your app collect or share any of the required user data types?** -> **No.**
- **Data collected:** None.
- **Data shared with third parties:** None.
- **Security practices:** Not applicable for transit (no network transmission); local app-private storage, Biometric lock, and Android Keystore protection documented in Privacy Policy.
*(Note: Verify Google Play Console's current questionnaire wording at submission time.)*

---

## 3. Dependency & Model Licensing Matrix

> **Rule:** Every library and bundled ML asset must have verified commercial redistribution rights before release.

| Component | Package / Artifact | License | Commercial Use | Verification Status |
| :--- | :--- | :--- | :--- | :--- |
| **AndroidX / Jetpack / Compose / Room / Hilt / WorkManager / DataStore / Biometric** | `androidx.*`, `com.google.dagger:hilt-*` | Apache 2.0 | Yes | Verified |
| **Kotlin & Coroutines** | `org.jetbrains.kotlin:*` | Apache 2.0 | Yes | Verified |
| **Coil 3** | `io.coil-kt.coil3:coil-compose` | Apache 2.0 | Yes | Verified (`3.6.3`) |
| **ML Kit Text Recognition v2 (Bundled)** | `com.google.mlkit:text-recognition:16.0.1`, `text-recognition-devanagari:16.0.1` | Google ML Kit Terms of Service (`developers.google.com/ml-kit/terms`) | Yes (review attribution & terms) | Checked; final legal review in Phase 14 |
| **LiteRT / MediaPipe Tasks** | `com.google.ai.edge.litert:2.3.2` / `com.google.mediapipe:tasks-text` | Apache 2.0 | Yes | Verified |
| **Embedding Model (Candidate A/B)** | `universal_sentence_encoder.tflite` or `all-MiniLM-L6-v2` (quantized) | Apache 2.0 | Yes | Verified; re-verify exact HuggingFace/AI Edge card on download in Phase 4 |
| **ObjectBox** *(Excluded)* | — | Apache 2.0 bindings / Proprietary core | Excluded in v1.0 (`ADR-003`) | Not used |

- **Open-Source License Attribution:** Integrate `com.mikepenz:aboutlibraries-compose` (or Gradle license plugin) in Phase 14 so Screen 17 renders complete, accurate OSS notices offline.
