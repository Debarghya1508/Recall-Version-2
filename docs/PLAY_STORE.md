# Google Play & Commercial Release Packet — Recall (`v1.1.0`)

> **Target Platform:** Google Play Store (`com.recall.app`)  
> **App Version:** `versionCode = 1`, `versionName = "1.0.0"` (Power Pack branch targeting `v1.1.0`)  
> **ADRs:** [DECISIONS.md](DECISIONS.md) (`ADR-001`, `ADR-005`, `ADR-006`, `ADR-009`, `ADR-010`, `ADR-014`, `ADR-023`, `ADR-025`, `ADR-026`)  
> **Public Privacy Policy Draft:** [PRIVACY_POLICY.md](PRIVACY_POLICY.md)  
> **License Attribution Matrix:** [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md)

---

## 1. Verified Policy & Platform Compliance (2026)

| Requirement | Policy / Rule | Recall Verified Implementation | Status |
| :--- | :--- | :--- | :--- |
| **Target API Level** | Starting **August 31, 2026**, new apps & updates must target **Android 16 (API 36)+**. | `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`. | **Verified** |
| **16 KB Memory Page Size** | API 35+ apps with 64-bit `.so` libraries must use 16 KB ELF alignment (`0x4000`) & uncompressed packaging. | `useLegacyPackaging = false` in `app/build.gradle.kts`; **all 12** `arm64-v8a` & `x86_64` `.so` files in `app-release.aab` (including ML Kit Image Labeling & Barhopper) verified at `min_p_align = 0x4000`. | **Verified** |
| **Photo & Video Permissions** | `READ_MEDIA_IMAGES` requires Google Play Photo & Video Permissions Declaration proving core continuous gallery indexing. | **Declared (`READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, `READ_EXTERNAL_STORAGE <= 32`)** per `ADR-025` for automatic offline OCR/search across screenshots & photos (`ALL_PHOTOS` / `SCREENSHOTS_ONLY`), with Photo Picker + Share fallback if denied. Must complete Play Console declaration at submission. | **Declaration Req.** |
| **Scoped Storage & Deletion** | Android 11+ prohibits silent gallery media deletion. | Recall Clean invokes `MediaStore.createDeleteRequest` system consent dialog (`ADR-019`). | **Verified** |
| **Notification Permission** | `POST_NOTIFICATIONS` runtime grant on Android 13+. | Requested contextually upon user reminder confirmation; in-app reminder list remains accessible if denied. | **Verified** |
| **Exact Alarm Restrictions** | `USE_EXACT_ALARM` prohibited outside Alarm/Clock/Calendar apps. | **Never declared.** Dual WorkManager + inexact `AlarmManager` fallback (`ADR-010`, `ADR-017`). | **Verified** |
| **Network & Backup Hygiene** | Offline privacy guarantee. | `INTERNET` & `ACCESS_NETWORK_STATE` stripped via `tools:node="remove"`; `android:allowBackup="false"` enforced. | **Verified** |
| **App Bundle & Signing** | Google Play mandates `.aab` and Play App Signing. | `bundle { abi { enableSplit = true }; density { enableSplit = true } }` configured in `app/build.gradle.kts`; release signing reads env/gitignored `keystore.properties` (zero hardcoded secrets). | **Verified** |

---

## 2. Observed Release Bundle & Binary Audit (`app-release.aab`)

Measured directly from `:app:bundleRelease :app:assembleRelease` (`versionCode = 1`, `versionName = "1.0.0"` with Power Pack features, R8 `isMinifyEnabled = true`, `isShrinkResources = true`):

- **Generated Artifacts:**
  - `app/build/outputs/bundle/release/app-release.aab`: **`81.73 MB`** (`85,702,631` bytes across all 4 ABIs + R8 mapping)
  - `app/build/outputs/apk/release/app-release-unsigned.apk`: **`149.15 MB`** (`156,396,916` bytes universal all-ABI R8 release APK)
- **AAB Size Component Breakdown (`app-release.aab`):**
  - `base/assets/` (including `all-MiniLM-L6-v2-int8.tflite` + `vocab.txt` + `open_source_licenses.txt` + ML Kit bundled OCR, Image Labeling & Barcode assets): **`24.28 MB`** compressed
  - `base/dex/`: **`2.64 MB`** compressed
  - `base/lib/arm64-v8a/` (6 `.so` libraries, including `libbarhopper_v3.so` & `libmlkitcommonpipeline.so`): **`12.20 MB`** compressed
  - All 4 ABIs (`arm64-v8a`, `armeabi-v7a`, `x86_64`, `x86`) + `base/res/` + `BUNDLE-METADATA/.../baseline.prof` + `proguard.map` bundled cleanly for Play ABI splits & ART startup optimization.
- **Estimated Single-ABI (`arm64-v8a`) Compressed Payload:** **`~39.13 MB`** (`assets + dex + arm64-v8a`, excl. <1 MB `res`), well within the `< 60 MB` Play download target *(exact Play Console / `bundletool` delivery estimate should be confirmed upon upload)*.

### Observed 64-Bit ELF `PT_LOAD` Alignment (`base/lib/arm64-v8a` & `x86_64`)

All **12** 64-bit native `.so` libraries across `base/lib/arm64-v8a` (`6`) and `base/lib/x86_64` (`6`) — including newly added `libbarhopper_v3.so` (Barcode/QR) and `libmlkitcommonpipeline.so` (Image Labeling), alongside `libmlkit_google_ocr_pipeline.so`, `libtensorflowlite_jni.so`, `libandroidx.graphics.path.so`, and `libdatastore_shared_counter.so` — were inspected directly inside `app-release.aab` and verified **`min_p_align = 0x4000` (PASS)** for 16 KB ELF page alignment.

---

## 3. Google Play Console Submission Packet

### 3.1 Store Listing Metadata Draft
- **App Name (<= 30 chars):** `Recall: Offline Visual Memory` *(29 chars)*
- **Short Description (<= 80 chars):** `Search screenshots offline with on-device OCR, semantic search & smart actions.` *(79 chars)*
- **Full Description Draft:**
  > **Capture anything. Find everything.**  
  > **Offline. Intelligent. Private.**
  >
  > Smartphones fill up with hundreds of screenshots — UPI payment receipts, train tickets, flight confirmations, internship posts, recipes, Wi-Fi passwords, and notes. Traditional galleries only sort by date.
  >
  > Recall transforms your screenshots into a structured, private visual memory system that runs **100% offline on your device**:
  > - **Hybrid Natural-Language Search:** Combine keyword search, exact PNR/UPI/amount matching, date filters, and on-device semantic meaning (`"Train ticket from last week"`, `"UPI payment of 500 rupees"`).
  > - **Offline OCR (Latin & Devanagari):** Extracts text and clickable bounding boxes on-device — works in Airplane Mode with zero internet permission.
  > - **Recall Lens & Smart Actions:** Tap amounts, URLs, phones, emails, PNRs, tracking IDs, or deadlines inside any screenshot to copy, open links, or confirm reminders.
  > - **Ask Recall & Connected Memories:** Ask factual questions like `"How much did I pay for my train ticket?"` with highlighted source citations, or explore grouped bookings and receipts.
  > - **Recall Clean & Biometric Lock:** Find exact or near-duplicate screenshots with system-confirmed cleanup, sensitive screenshot exclusion, `FLAG_SECURE` screen protection, and optional Biometric Lock.
  >
  > *Note on v1.0.0 scope: Searches recognized Latin and Devanagari text; unlabelled object/color-only search and Bengali script OCR are not supported in v1.0.*
- **What's New (`1.0.0` Release Notes):**
  - Initial v1.0.0 commercial release: offline OCR + on-device MiniLM semantic embeddings, hybrid search, Smart Collections, Recall Lens, Recall Remind, Ask Recall, Connected Memories, Recall Clean, Biometric Lock, and synthetic offline demo dataset.

### 3.2 Google Play Data Safety Form Answers
- **Collect or share any user data types?** -> **No.**
- **Data collected:** None (`INTERNET` & `ACCESS_NETWORK_STATE` permissions are stripped via `tools:node="remove"`).
- **Data shared with third parties:** None.
- **Security practices:** Local Android Keystore AES-GCM protection, optional `BiometricPrompt` lock, `FLAG_SECURE` privacy shielding, `allowBackup="false"`, and full one-tap index wipe documented in [PRIVACY_POLICY.md](PRIVACY_POLICY.md).

### 3.3 App Access & Reviewer Instructions (Play Console)
- **Login required?** -> **No.** Recall requires no user account, cloud sign-in, or internet access.
- **How reviewers can test core features immediately:**
  1. Launch Recall and complete the 1-screen onboarding (no permissions required; works in Airplane Mode).
  2. Tap **Load Demo Dataset** on Home (or Onboarding) to populate synthetic travel tickets, UPI receipts, internship postings, and receipts without selecting personal photos, or use **Import Screenshots** via Android Photo Picker.
  3. Test Natural Language Search, Ask Recall (`"How much did I pay for my train ticket?"`), Recall Lens bounding-box actions, Recall Remind, Connected Memories, Recall Clean duplicate review, and **Settings -> Privacy & Security** Biometric Lock & Data Wipe.

---

## 4. Verified Dependency & Model License Matrix

Complete verified coordinates (`releaseRuntimeClasspath`) are documented in [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md) and bundled in-app in [open_source_licenses.txt](../app/src/main/assets/open_source_licenses.txt) (displayed offline on Screen 17). Key dependencies:
- **AndroidX / Compose BOM (`2026.06.01`) / Room (`2.8.5`) / Work (`2.12.0`) / DataStore (`1.3.0`) / Biometric (`1.4.0`) / Hilt (`2.58`):** Apache 2.0
- **Kotlin (`2.2.20`) / Coroutines (`1.10.2`) / Serialization (`1.9.0`) / Coil 3 (`3.3.0`, no `coil-network-*`):** Apache 2.0
- **LiteRT (`1.4.2`) & `all-MiniLM-L6-v2` (INT8 quantized):** Apache 2.0
- **ML Kit Text Recognition v2 (`16.0.1` Latin & Devanagari), Image Labeling (`17.0.9`) & Barcode Scanning (`17.3.0`):** Google ML Kit Terms of Service

---

## 5. Pre-Submission Operator Checklist (Human / Hardware Gates)
1. Publish [PRIVACY_POLICY.md](PRIVACY_POLICY.md) to a public HTTPS URL (`Q-004`) and replace `[REPLACE_WITH_SUPPORT_EMAIL]`.
2. Provision production Play upload keystore (`keystore.properties` gitignored or CI secrets `RECALL_RELEASE_*`) and run `./gradlew :app:bundleRelease --no-daemon` to generate the signed `.aab`.
3. Run `bundletool build-apks` + `connectedDebugAndroidTest` on physical API 26–36 device (`ENV-001`) and verify TalkBack traversal, R8 release runtime flow, and Google Play Pre-Launch Report with 0 crashes.
