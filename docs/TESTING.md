# Testing, Quality Assurance & Verification Strategy — Recall

> **Governance:** [AGENTS.md](../AGENTS.md) | **Roadmap:** [ROADMAP.md](ROADMAP.md)  
> **AI/ML Evaluation:** [AI_ML_SPEC.md](AI_ML_SPEC.md) | **Performance:** [PERFORMANCE.md](PERFORMANCE.md)

---

## 1. Test Pyramid & Coverage Mandates

1. **JVM Unit Tests (`src/test/`, JUnit 5/4 + Truth + Turbine + MockK/Fakes):**
   - Pure Kotlin domain & retrieval logic: `QueryParser` (Indian currencies, PNR, relative dates), `EntityExtractor` (all 11 types + Indian edge cases), `HybridSearchEngine` (RRF, threshold gating, exact-ID boost), `AskRecallEngine`, `MemoryGraphEngine` (anti-merge guardrails), `DuplicateFinder` (template receipt rejection), `VectorBlobCodec`, `LogRedactor`.
   - ViewModels tested with `UnconfinedTestDispatcher` / `StandardTestDispatcher` + `Turbine` verifying state transitions, cancellation, and error states.
2. **Android Instrumentation Tests (`src/androidTest/`):**
   - **Room DAOs & Migrations:** In-memory DB tests + `MigrationTestHelper` validating every schema version transition (`fallbackToDestructiveMigration` banned).
   - **WorkManager Pipeline:** `WorkManagerTestInitHelper` verifying idempotency, process-death/retry recovery, and corrupt-file failure states.
   - **ML Kit & LiteRT Smoke Tests:** Real bitmap OCR (Latin + Devanagari) and embedding inference on emulator/device in airplane mode.
   - **Security & Notifications:** Keystore AES-GCM round-trip, `BootAndTimezoneReceiver` reminder rescheduling.
3. **Compose UI & Accessibility Tests:**
   - Navigation flows across all 17 screens, empty/loading/error states, sensitive thumbnail masking, user confirmation dialogs on Recall Clean & Recall Remind.
   - Accessibility checks (`AccessibilityChecks.enable()` / touch target >= 48 dp / `contentDescription` verification).
4. **Macrobenchmark & Scale Tests (`:benchmark`):**
   - Cold startup, 10k-item search latency (`P50`/`P95`), and Baseline Profile generation.
5. **Python AI/ML Research Evaluation (`ml-eval/`):**
   - Offline reproducible pytest/eval script over train/val/test splits comparing the 5 retrieval baselines (`AI_ML_SPEC.md` §9).

---

## 2. Adversarial Edge-Case Test Matrix

| Edge Case | Required System Behavior | Verification Layer |
| :--- | :--- | :--- |
| **App killed mid-indexing** | WorkManager resumes `QUEUED`/`PROCESSING` job without duplicate rows | Instrumentation |
| **Airplane mode on first launch** | Demo dataset, OCR, embeddings, search, Ask Recall all succeed | Manual + Instrumentation |
| **Corrupted / 0-byte image** | Transitions to `FAILED_CORRUPT`, retryable or removable, no crash | Unit + Instrumentation |
| **Gallery original deleted** | Displays cached thumbnail + OCR/entities with `MEDIA_UNAVAILABLE` prompt | Instrumentation |
| **Revoked Photo Picker URI** | `SecurityException` caught cleanly; marked `MEDIA_UNAVAILABLE` | Unit + Instrumentation |
| **Huge image (e.g., 1440×12000 long scroll)** | Bounded downsampling prevents OOM; block chunking preserves full text | Instrumentation |
| **Empty OCR (blank/meme image)** | Marked `INDEXED` with empty OCR; excluded gracefully from text QA | Unit + Instrumentation |
| **Two distinct UPI receipts (same app)** | **Not** flagged as near-duplicates due to distinct Txn ID / amount | Unit |
| **Bengali screenshot imported** | Does not crash; surfaces polite unsupported-script notice if empty OCR | Instrumentation |
| **Process death while Biometric locked** | Recreated activity remains locked with `FLAG_SECURE` intact | Manual + UI Test |
| **Timezone change / Device reboot** | `BootAndTimezoneReceiver` recalculates and reschedules pending reminders | Instrumentation |

---

## 3. Static Analysis & CI/CD Gates

- **CI Pipeline (GitHub Actions):** Triggered on PR & `main` push:
  1. `./gradlew ktlintCheck detekt` (formatting & static complexity)
  2. `./gradlew testDebugUnitTest`
  3. `./gradlew lintDebug` (Android Lint, unused resources, accessibility, security)
  4. **Manifest Verification Check:** Automated assertion that `INTERNET` and `READ_MEDIA_IMAGES` and `USE_EXACT_ALARM` are **absent** from merged release `AndroidManifest.xml`.
  5. `./gradlew bundleRelease` (with 16 KB `.so` alignment inspection via `readelf` / Python ELF check).

---

## 4. Independent Phase 13 Code Audit Checklist

- Verify zero hardcoded secrets, zero cloud URLs, zero analytics/crash SDKs.
- Verify zero `Dispatchers.Main` blocking I/O or ML inference.
- Verify all open-source licenses attributed in `Help / About / Open-Source Licenses`.
- Verify all claims in `PROGRESS.md` and `PERFORMANCE.md` match actual observed tool output.
