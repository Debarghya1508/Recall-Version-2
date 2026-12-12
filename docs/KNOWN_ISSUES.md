# Known Issues, Technical Debt & Unresolved Questions — Recall

> **Last Updated:** 2026-12-12 (Post-v1.4.1 Physical ARM64 Hardware Verification on OPPO CPH2737)  
> **Related Docs:** [DECISIONS.md](DECISIONS.md) | [PROGRESS.md](PROGRESS.md)

---

## 1. Environment Notes & Remaining Optional Tooling

| ID | Severity | Description | Resolution Path |
| :--- | :--- | :--- | :--- |
| **`ENV-001`** | **Resolved (Dev/Test)** | **Verified on Physical ARM64 (`OPPO CPH2737`, SDK 36) & API 36 16 KB Emulator (`recall_api36_ps16k`):** Executed all `4/4` instrumentation suites on both real ARM64 hardware and 16 KB emulator (`LiteRtTextEmbedderTest`, `ScreenshotDaoTest`, `HybridSearchBenchmarkTest`), plus R8 cold start (`1,069 ms`, `~82.7 MB` PSS), Photo Picker import, Recall Clean near-duplicate guardrails, and `BiometricPrompt` background lock. | Remaining manual operator QA: physical TalkBack swipe check, real Gallery `MediaStore.createDeleteRequest` confirm tap on personal device, `bundletool` single-ABI check, and Play Console Pre-Launch Report. |
| **`ENV-002`** | **Medium** | **Python Sandbox Access Restricted:** `python.exe` execution is restricted inside the agent sandbox (`ResourceUnavailable` / `UnauthorizedAccessException` on `anaconda3`). | Run Phase 12 `ml-eval/` Python scripts from an external user terminal/IDE environment. |
| **`ENV-003`** | **Low** | **`android.exe` Embedded JRE Failure:** Android `cmdline-tools` `android.exe` fails loading its bundled Java 25 `jimage.dll` in this Windows shell. | SDK packages are managed directly via Google's `repository2-3.xml` or Android Studio SDK Manager UI; Gradle builds use Temurin JDK 21 directly. |
| **`ENV-004`** | **Low** | **Windows Application Control Blocks Robolectric Native DLLs:** Windows Smart App Control blocks unsigned temporary DLLs (`conscrypt_openjdk_jni`, `robolectric-nativeruntime` SQLite). | Compose UI JVM tests use `@ConscryptMode(ConscryptMode.Mode.OFF)`; Room SQLite `@Fts4` DAO tests live in `src/androidTest/` for execution on Android/Linux CI emulators alongside pure-JVM schema tests. |

*(Previously recorded `BLK-001` GitHub setup and `BLK-002` JDK/Android SDK toolchain blockers are **RESOLVED**.)*

---

## 2. Explicit Functional Limitations & Deferred Scope (By Design)

| ID | Category | Limitation | Target Resolution |
| :--- | :--- | :--- | :--- |
| **`LIM-001`** | **OCR Scripts** | Bengali (`bn`) and non-Latin/non-Devanagari scripts (Tamil, Telugu, Arabic, etc.) are **unsupported** by ML Kit Text Recognition v2 (`ADR-005`). | Documented in v1.0 UI; pluggable `OcrEngine` allows future engine integration in v1.1+. |
| **`LIM-002`** | **Visual Search** | Bundled ML Kit Image Labeling, dominant HSV color tags, and `Find Similar` palette/pHash similarity now support common object & color queries on zero-text photos (`ADR-026`); open-vocabulary dual-encoder multimodal search (e.g., dense natural-language image captions via MobileCLIP/SigLIP) remains excluded to stay under `< 60 MB`. | Re-evaluate heavier CLIP/SigLIP only with Play Asset Delivery in future major versions. |
| **`LIM-003`** | **Play Policy Declaration** | Declaring `READ_MEDIA_IMAGES` for automatic All-Photos & Screenshot discovery (`ADR-025`) requires submitting Google Play's **Photo & Video Permissions Declaration** demonstrating core offline visual-memory indexing; manual Photo Picker + Share fallback remain built in. | Complete Play Console Photo & Video Permissions Declaration & screencast during Play submission. |
| **`LIM-004`** | **Generative QA** | Ask Recall uses deterministic extractive QA & templates—no free-form generative LLM (`ADR-008`). | Re-evaluate only if on-device LLM hardware/size/hallucination constraints pass Phase 12+ gates. |
| **`LIM-005`** | **Vault Boundary** | Recall's Biometric Lock protects Recall's index and app-private copies, **not** original files stored in the device's system Gallery (`ADR-009`). | Clearly disclosed in Onboarding, Privacy & Security screen, and Vault copy. |

---

## 3. Open Technical Questions to Resolve via Experiments

1. **`Q-001` (v1.4.1 Physical ARM64 Hardware Verified):** Full R8-minified `v1.4.1` (`versionCode = 5`) `app-release.aab` measures **`82.53 MB`** (`86,536,484` bytes) with `arm64-v8a`-filtered bundle entries at **`45.20 MB`** incl. metadata (`base/assets 24.28 + base/dex 2.90 + base/lib/arm64-v8a 12.20 + base/res 0.15 MB`). On physical **OPPO CPH2737** (`arm64-v8a`, SDK 36), all **6/6** instrumentation tests (`LiteRtTextEmbedderTest` `1.284s`, `ScreenshotDaoTest` incl. 3,000-row `CursorWindow` test `10.096s`, and `HybridSearchBenchmarkTest` `11.77s`) passed, and live over-the-top `v1.4.1` launch on the real gallery database measured **`804 ms`** cold start with **`0` `CursorWindow` errors** and **`0` crashes**. *(Earlier `v1.2.0` ingestion profiling also verified `Native Heap` reduction from `1.68 GB` to `291,992 KB` with zero `JpegOal` errors, and all 12 64-bit `.so` libraries at `0x4000`.)*
2. **`Q-002` (Implemented & Photo Picker Verified):** `dHash`/`pHash` thresholds + `TXN_ID`/`AMOUNT`/`DATE` receipt guardrails passed Photo Picker integration (`receipt_orig.png` + `receipt_near_dup.jpg` grouped; distinct `UTR 998877665544` receipt excluded cleanly); larger personal-gallery corpus calibration remains ongoing in Play Testing.
3. **`Q-003` (Verified on Host JVM, API 36 16 KB Emulator & Physical ARM64):** Host 10,000-vector scan (`6.66 ms` vec P95 / `9.45 ms` hybrid P95), API 36 16 KB emulator `HybridSearchBenchmarkTest` (`12.011s`), and physical **OPPO CPH2737** `HybridSearchBenchmarkTest` (**`7.489s`**) + `ScreenshotDaoTest` (**`0.183s` / `0.074s`**) all passed.
4. **`Q-004` (Phase 14 Drafted / Hosting Pending):** Complete Privacy Policy authored in [PRIVACY_POLICY.md](PRIVACY_POLICY.md); operator must publish to a public HTTPS URL and populate the Play Console support email prior to store submission.
