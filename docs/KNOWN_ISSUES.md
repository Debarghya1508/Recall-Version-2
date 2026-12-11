# Known Issues, Technical Debt & Unresolved Questions — Recall

> **Last Updated:** 2026-12-11 (Post-Phase 13 Independent Audit)  
> **Related Docs:** [DECISIONS.md](DECISIONS.md) | [PROGRESS.md](PROGRESS.md)

---

## 1. Environment Notes & Remaining Optional Tooling

| ID | Severity | Description | Resolution Path |
| :--- | :--- | :--- | :--- |
| **`ENV-001`** | **Low** | **Android Emulator & NDK Not Installed Yet:** Core Android SDK 36 (`platforms;android-36`, `build-tools;36.0.0`, `platform-tools` / `adb`) is installed for Gradle builds and physical-device ADB testing; Android Emulator system images and NDK `r28+` (~750 MB) were deferred to avoid premature disk bloat. | Install `ndk;28.2.13676358` before Phase 14 16 KB `.so` `readelf` audit (or Phase 12 if JNI NEON is evaluated) and an API 36 emulator image or physical device for UI tests. |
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

1. **`Q-001` (Phase 4 Decision + Remaining Device Benchmark):** `all-MiniLM-L6-v2-int8.tflite` (22.62 MiB) + `vocab.txt` (226 KB) + LiteRT `1.4.2` (`4.27 MiB arm64-v8a`) was selected and bundled (`ADR-014`). Unstripped universal debug APK is `108.01 MB` (`113,255,041` bytes); exact R8 + single-ABI AAB download footprint (`bundletool` vs 60 MB target), real-device P50/P95 embedding inference latency, and hardware TalkBack audit remain open until Phase 14 release build & connected-device verification (`ENV-001`).
2. **`Q-002` (Phase 10 Implemented / Device Tuning Open):** `dHash`/`pHash` thresholds paired with distinct `TRANSACTION_ID`/`AMOUNT`/`DATE` receipt-template guardrails are implemented in `DuplicateFinder` and verified via unit tests; real-gallery perceptual threshold calibration awaits Phase 14 hardware evaluation.
3. **`Q-003` (Phase 5/12 Benchmark):** Host JDK 21 10,000-vector scan (`6.66 ms` vector P95 / `9.45 ms` hybrid P95 via `ScaleAndEvaluationBenchmarkTest`) verified (`ADR-022`); on-device ARM64 `HybridSearchBenchmarkTest` & `ScreenshotDaoTest` remain compiled (`compileDebugAndroidTestKotlin`) and queued for hardware/Linux CI execution (`ENV-001`).
4. **`Q-004` (Phase 14 Compliance):** Confirm exact Privacy Policy hosting URL (e.g., GitHub Pages or ChiSquareX domain) required for Google Play Console submission.
