# Known Issues, Technical Debt & Unresolved Questions — Recall

> **Last Updated:** 2026-12-11 (Post-Phase 14 & API 36 16 KB Emulator Verification)  
> **Related Docs:** [DECISIONS.md](DECISIONS.md) | [PROGRESS.md](PROGRESS.md)

---

## 1. Environment Notes & Remaining Optional Tooling

| ID | Severity | Description | Resolution Path |
| :--- | :--- | :--- | :--- |
| **`ENV-001`** | **Low** | **Emulator Installed (`recall_api36_ps16k`); Physical ARM64 Device Remaining:** Android Emulator (`37.4.3`) + `system-images;android-36;google_apis_ps16k;x86_64` (`getconf PAGESIZE = 16384`) are installed and verified via `connectedDebugAndroidTest` (`4/4` instrumentation tests passing) and R8 release smoke install; physical ARM64 device testing and NDK remain optional. | Connect physical ARM64 hardware for `bundletool` single-ABI check, real ARM64 P50/P95 profiling, live TalkBack gesture walkthrough, and Play Console Pre-Launch Report. |
| **`ENV-002`** | **Medium** | **Python Sandbox Access Restricted:** `python.exe` execution is restricted inside the agent sandbox (`ResourceUnavailable` / `UnauthorizedAccessException` on `anaconda3`). | Run Phase 12 `ml-eval/` Python scripts from an external user terminal/IDE environment. |
| **`ENV-003`** | **Low** | **`android.exe` Embedded JRE Failure:** Android `cmdline-tools` `android.exe` fails loading its bundled Java 25 `jimage.dll` in this Windows shell. | SDK packages are managed directly via Google's `repository2-3.xml` or Android Studio SDK Manager UI; Gradle builds use Temurin JDK 21 directly. |
| **`ENV-004`** | **Low** | **Windows Application Control Blocks Robolectric Native DLLs:** Windows Smart App Control blocks unsigned temporary DLLs (`conscrypt_openjdk_jni`, `robolectric-nativeruntime` SQLite). | Compose UI JVM tests use `@ConscryptMode(ConscryptMode.Mode.OFF)`; Room SQLite `@Fts4` DAO tests live in `src/androidTest/` for execution on Android/Linux CI emulators alongside pure-JVM schema tests. |

*(Previously recorded `BLK-001` GitHub setup and `BLK-002` JDK/Android SDK toolchain blockers are **RESOLVED**.)*

---

## 2. Explicit Functional Limitations & Deferred Scope (By Design)

| ID | Category | Limitation | Target Resolution |
| :--- | :--- | :--- | :--- |
| **`LIM-001`** | **OCR Scripts** | Bengali (`bn`) and non-Latin/non-Devanagari scripts (Tamil, Telugu, Arabic, etc.) are **unsupported** by ML Kit Text Recognition v2 (`ADR-005`). | Documented in v1.0 UI; pluggable `OcrEngine` allows future engine integration in v1.1+. |
| **`LIM-002`** | **Visual Search** | Text-to-image queries with zero OCR text (e.g., `"blue shirt"` on an unlabelled photo) are **excluded from v1.0** (`ADR-007`). | Gated behind Phase 10B feasibility test (MobileCLIP/SigLIP size & RAM budget) + optional Play Asset Delivery. |
| **`LIM-003`** | **Media Ingestion** | Automatic background scanning of `DCIM/Screenshots` via `READ_MEDIA_IMAGES` is **excluded from v1.0** to ensure Google Play Policy compliance (`ADR-002`). | Evaluate Play Console declaration feasibility in v1.1+. |
| **`LIM-004`** | **Generative QA** | Ask Recall uses deterministic extractive QA & templates—no free-form generative LLM (`ADR-008`). | Re-evaluate only if on-device LLM hardware/size/hallucination constraints pass Phase 12+ gates. |
| **`LIM-005`** | **Vault Boundary** | Recall's Biometric Lock protects Recall's index and app-private copies, **not** original files stored in the device's system Gallery (`ADR-009`). | Clearly disclosed in Onboarding, Privacy & Security screen, and Vault copy. |

---

## 3. Open Technical Questions to Resolve via Experiments

1. **`Q-001` (Phase 14 Release Bundle & API 36 16 KB Verified / Physical ARM64 Open):** Full R8-minified `app-release.aab` measures **`52.95 MB`** (`55,517,230` bytes) with **`~30.48 MB`** compressed `arm64-v8a` payload, all 8 64-bit `.so` files verified at **`0x4000`**, and **`LiteRtTextEmbedderTest` (`1/1`)** + R8 release APK executed cleanly on API 36 (`16384` byte page-size kernel). Physical ARM64 device P50/P95 latency, `bundletool`, and Play Pre-Launch Report remain open until physical hardware connection.
2. **`Q-002` (Phase 10 Implemented / Device Tuning Open):** `dHash`/`pHash` thresholds paired with distinct `TRANSACTION_ID`/`AMOUNT`/`DATE` receipt-template guardrails are implemented in `DuplicateFinder` and verified via unit tests; real-gallery perceptual threshold calibration awaits real-device evaluation.
3. **`Q-003` (Verified on Host JVM & API 36 Emulator / Physical ARM64 Open):** Host JDK 21 10,000-vector scan (`6.66 ms` vector P95 / `9.45 ms` hybrid P95) AND Android 16 16 KB emulator **`HybridSearchBenchmarkTest` (`1/1`, `12.011s`)** & **`ScreenshotDaoTest` (`2/2`)** passed cleanly; physical ARM64 profiling remains queued for connected hardware.
4. **`Q-004` (Phase 14 Drafted / Hosting Pending):** Complete Privacy Policy authored in [PRIVACY_POLICY.md](PRIVACY_POLICY.md); operator must publish to a public HTTPS URL and populate the Play Console support email prior to store submission.
