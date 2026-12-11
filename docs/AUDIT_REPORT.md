# Independent Code, Security, Accessibility & Quality Audit Report — Recall (Phase 13)

> **Date:** 2026-12-11  
> **Scope:** Independent audit against `AGENTS.md`, `docs/TESTING.md` (§2 & §4), `docs/SECURITY.md`, and `docs/PLAY_STORE.md`  
> **Repository:** `c:\Users\rikde\Desktop\recall v2` (`origin/main`)  
> **Verified Baseline:** `91/91` JVM & Robolectric tests across 41 suites (`0` failed, `0` skipped)

---

## 1. Executive Audit Verdict

Recall **passes** all host-executable static analysis, dependency graph, manifest privacy, adversarial edge-case, accessibility semantics, and compilation gates for Phase 13. Three accessibility/attribution gaps and explicit R8 ProGuard keep-rule gaps identified during inspection were remediated and re-verified on the green build.

Physical-device verification (`ENV-001`: live TalkBack gesture walkthrough, `androidTest` Room `@Fts4`/LiteRT runtime execution, signed release `.apk`/`.aab` `bundletool` profiling) and local Python evaluation (`ENV-002`) remain cleanly separated as pre-submission hardware gates in **Phase 14**.

---

## 2. Static, Dependency & Manifest Audit (`TESTING.md` §4)

| Audit Gate | Method / Command | Observed Result | Status |
| :--- | :--- | :--- | :--- |
| **Hardcoded Secrets / Keys** | Source regex scan (`AIza`, `BEGIN RSA`, `BEGIN PRIVATE`, `SECRET_KEY`, `API_KEY`, `PASSWORD=`) across `app`, `core/*`, `feature/*` | **0 matches** across all production Kotlin sources | **PASS** |
| **Network / Cloud Telemetry SDKs** | Source & `:app:dependencies --configuration releaseRuntimeClasspath --no-daemon` | **0** `OkHttp`, `Retrofit`, `Ktor`, `HttpURLConnection`, `Crashlytics`, `Sentry`, `coil-network`, or `security-crypto` dependencies. Only inert transitive `firebase-encoders`/`firebase-components`/`firebase-annotations` utility metadata bundled internally by ML Kit v2; **zero** network transport or analytics SDKs. | **PASS** |
| **Merged Manifest Permissions** | `app/build/intermediates/merged_manifests/debug/processDebugManifest/AndroidManifest.xml` | Declares only `POST_NOTIFICATIONS`, `USE_BIOMETRIC`, `USE_FINGERPRINT`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE`, `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`. **Zero** `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_IMAGES`, or `USE_EXACT_ALARM`. `android:allowBackup="false"` enforced. | **PASS** |
| **Main-Thread Blocking I/O** | Source scan for `runBlocking` and `Dispatchers.Main` across `src/main` | **0** `runBlocking` calls; `Dispatchers.Main` referenced only in `DispatchersModule.provideMainDispatcher()`. All OCR, LiteRT inference, hashing, DB, and vector scans run on injected `IoDispatcher`/`DefaultDispatcher`. | **PASS** |
| **Sensitive Data & Log Redaction** | Static review + `LogRedactorTest` + `RecallAccessibilityAuditTest` | URIs, UPI/email handles, PAN identifiers, OTP/PIN/CVV tokens, and currency strings stripped via `LogRedactor`. Sensitive screenshots mask grid preview thumbnails (`"Sensitive screenshot preview hidden"`), skip reminder notifications, and exclude search previews. | **PASS** |
| **Static Analysis & Lint** | `gradlew.bat lintDebug ktlintCheck detekt --no-daemon` | **0** ktlint violations, **0** detekt findings, **0** Android Lint errors across all 22 Gradle modules. | **PASS** |
| **Release Kotlin Compilation** | `gradlew.bat compileReleaseKotlin compileDebugAndroidTestKotlin --no-daemon` | All release Kotlin sources and `androidTest` instrumentation sources compile cleanly (`0` errors). | **PASS** |

---

## 3. Audit Findings & Remediations Applied in Phase 13

| ID | Category | Finding Identified | Remediation Applied & Verified File |
| :--- | :--- | :--- | :--- |
| **`AUD-001`** | Accessibility (Touch Target) | Memory cluster thumbnail remove action inside `ConnectedMemoriesScreen.kt` used a `22.dp` touch target (`Surface` clickable), below Material/Android `48.dp` accessibility guidelines, and the thumbnail lacked `Role.Button` / `contentDescription`. | Wrapped visual `22.dp` remove badge inside a `48.dp` `IconButton` and added `.clickable(role = Role.Button)` + `.semantics { contentDescription = "Open memory screenshot $sid" }` in [ConnectedMemoriesScreen.kt](file:///c:/Users/rikde/Desktop/recall%20v2/feature/memories/src/main/kotlin/com/recall/app/feature/memories/ConnectedMemoriesScreen.kt#L301-L320). |
| **`AUD-002`** | Accessibility (TalkBack Canvas) | `RecallLensOverlay` rendered OCR bounding boxes purely in Compose `Canvas`, leaving individual text blocks unreachable to non-sighted TalkBack gesture traversal. | Added `CustomAccessibilityAction` entries (`"Select block: ..."`, up to 25 blocks) and block-count label (`"Interactive Recall Lens viewer with ${blocks.size} text blocks"`) in [RecallLensOverlay.kt](file:///c:/Users/rikde/Desktop/recall%20v2/core/ui/src/main/kotlin/com/recall/app/core/ui/components/RecallLensOverlay.kt#L96-L104). Verified via `RecallAccessibilityAuditTest`. |
| **`AUD-003`** | Commercial Licensing (`PLAY_STORE.md`) | Screen 17 (`HelpAboutLicensesScreen`) omitted explicit `LiteRT Runtime (litert:1.4.2)` and `Sentence-Transformers all-MiniLM-L6-v2 (INT8 quantized) — Apache License 2.0` attributions. | Added explicit LiteRT `1.4.2`, `all-MiniLM-L6-v2 (INT8 quantized)` Apache 2.0, and ML Kit Text Recognition v2 notices in [SettingsScreens.kt](file:///c:/Users/rikde/Desktop/recall%20v2/feature/settings/src/main/kotlin/com/recall/app/feature/settings/SettingsScreens.kt#L350-L359). |
| **`AUD-004`** | Release R8 Safety | `app/proguard-rules.pro` lacked explicit keep rules for type-safe `@kotlinx.serialization.Serializable` Navigation routes (`com.recall.app.core.ui.navigation.**`) and `BiometricPrompt$AuthenticationCallback`. | Added serialization companion/class keep rules and biometric callback keep rule in [proguard-rules.pro](file:///c:/Users/rikde/Desktop/recall%20v2/app/proguard-rules.pro#L1-L11). |

---

## 4. Adversarial Edge-Case & Accessibility Test Expansion

Added in Phase 13 and executed inside the green `91/91` verification run:

1. **`AdversarialPipelineEdgeCasesTest` (`3/3` passed):**
   - Image with zero OCR text (`empty`) produces zero chunks, zero entities, and valid `MISCELLANEOUS` fallback categorization without throwing.
   - Unsupported Bengali Unicode script (`"আমার ট্রেন টিকিট ২০২৬ কলকাতা"`) passes safely through normalization, chunking, extraction, and classification (`OcrScript.LATIN` fallback / empty script set) without crash.
   - 500-word long-scroll receipt screenshot across 10 OCR blocks produces deterministic, token-bounded embedding chunks.
2. **`RecallAccessibilityAuditTest` (`2/2` passed, Robolectric API 34):**
   - Sensitive `ScreenshotGridCard` hides screenshot text/URI and announces `"Sensitive screenshot preview hidden"`.
   - `RecallLensOverlay` exposes `SemanticsActions.CustomActions` for OCR block selection under TalkBack.

---

## 5. Observed Automated Test & Artifact Summary

- **Final Command (`Command exited with code 0`):**
  `.\gradlew.bat ktlintFormat :core:model:test testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin compileReleaseKotlin lintDebug ktlintCheck detekt --no-daemon`
- **Total Verified Unit & Robolectric Tests:** **`91` tests across 41 suites, `0` failures, `0` errors, `0` skipped** (including `AdversarialPipelineEdgeCasesTest` 3/3, `RecallAccessibilityAuditTest` 2/2, `ScaleAndEvaluationBenchmarkTest` 2/2, `RecallComponentsUiTest` 4/4, `RecallLensOverlayUiTest` 1/1, and all `:core:*` and `:feature:*` suites).
- **Debug Universal APK Footprint:** `113,255,041` bytes (`108.01 MB`, unstripped multi-ABI debug artifact; release `.aab` per-ABI split target evaluated in Phase 14).
- **Compiled Instrumentation Suites (`compileDebugAndroidTestKotlin` passing, device run queued for Phase 14 / CI emulator):**
  - `core/ai/src/androidTest/kotlin/com/recall/app/core/ai/LiteRtTextEmbedderTest.kt`
  - `core/database/src/androidTest/kotlin/com/recall/app/core/database/ScreenshotDaoTest.kt`
  - `core/retrieval/src/androidTest/kotlin/com/recall/app/core/retrieval/HybridSearchBenchmarkTest.kt`

---

## 6. Pending Hardware & Pre-Release Gates (Phase 14)

- Run `connectedDebugAndroidTest` on API 26–36 physical device / Linux CI emulator (`ENV-001`) to execute `ScreenshotDaoTest`, `LiteRtTextEmbedderTest`, and `HybridSearchBenchmarkTest`.
- Build R8-minified release `.apk` / `.aab` (`bundleRelease`), measure single-ABI Play download size (`bundletool`) against the `< 60 MB` target, verify 16 KB ELF alignment with `llvm-readelf`, and validate biometric lock + TalkBack swipe gestures on physical hardware.
- Optionally run `ml-eval/evaluate_recall.py` from an external Python environment (`ENV-002`).
