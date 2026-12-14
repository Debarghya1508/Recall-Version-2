# RECALL 2.0 — Baseline Audit Report (Phase 15)

> **Baseline Repository:** `Debarghya1508/Recall-Version-2` (`c:\Users\rikde\Desktop\recall v2`)  
> **Baseline Commit:** `6218834` (`v1.4.1`, `versionCode = 5` — `v1.4.0` `42dd8fd` plus `ADR-030` `CursorWindow` hotfix)  
> **Audit Branch:** `feat/recall-2.0`  
> **Audit Date:** 2026-12-15

---

## 1. Reproducible Baseline Measurement (`6218834`)

Executed directly on clean checkout `6218834` via:
`.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon`

| Gate / Artifact | Observed Result | Notes |
| :--- | :--- | :--- |
| **Build & Static Analysis** | **`BUILD SUCCESSFUL` (`386.7s`, exit `0`)** | `ktlintCheck`, `detekt`, `lintDebug`, `:core:model:test`, `:app:bundleRelease` |
| **Unit & Robolectric Suites** | **`112` tests across `47` suites (`0` failed, `0` skipped, `0` errors)** | Verified from XML reports |
| **Release App Bundle (`app-release.aab`)** | **`86,536,484` bytes (`82.53 MB`)** | Universal 4-ABI R8-minified bundle (`arm64-v8a` filtered entries incl. metadata previously measured `45.20 MB`) |
| **Bundled ML Assets (`core/ai/src/main/assets/`)** | `all-MiniLM-L6-v2-int8.tflite` (`23,719,920` B / `22.62 MB`), `vocab.txt` (`231,508` B) | Plus ML Kit bundled Latin/Devanagari OCR, Image Labeling, Barcode native `.so` & assets |
| **Permission & Manifest Check** | **`0` `INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`** | Explicitly stripped via `tools:node="remove"` in [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) |
| **Local Devices / Emulators** | Physical USB device: **None connected during Phase 15**; AVD: **`recall_api36_ps16k` available** | Prior physical `OPPO CPH2737` `6218834` run recorded `6/6` instrumentation pass & `804 ms` cold start (`337.9 MB` active indexing PSS) |

---

## 2. Investigation: Cold-Start PSS Growth (~82.7 MB / ~92 MB in v1.1 -> ~148 MB in v1.4)

Review of [RecallApplication.kt](../app/src/main/kotlin/com/recall/app/RecallApplication.kt), [MainActivity.kt](../app/src/main/kotlin/com/recall/app/MainActivity.kt), and release dependencies explains the observed PSS jump across `v1.1 -> v1.4.0`:

1. **Eager 7-Way Cold-Start Workload ([RecallApplication.kt#L71-L82](../app/src/main/kotlin/com/recall/app/RecallApplication.kt#L71-L82)):**
   - Immediately upon `Application.onCreate()`, `appScope.launch` invokes **seven** DB/WorkManager/Sync/Vector operations sequentially: `recoverInterruptedJobs()`, `enqueueStaleEmbeddingReindex()`, `enqueueUnclassifiedBackfill()`, `enqueueEntityBackfill()`, `ensureAutoSyncScheduled()`, `syncNow()`, and `searchRepository.warmupVectorIndex()`.
   - Simultaneously, [MainActivity.kt#L162](../app/src/main/kotlin/com/recall/app/MainActivity.kt#L162) invokes `syncNewMediaOnForeground()` during `ProcessLifecycleOwner` `onStart()`.
   - Triggering WorkManager workers and vector warmup right during cold startup forces SQLite page caches, ML Kit C++ vision pipelines (`libbarhopper_v3.so`, `libmlkitcommonpipeline.so`), LiteRT C++ runtime (`libtensorflowlite_jni.so`), and Room query buffers to map pages into process PSS immediately (`v1.4.0` R8 idle snapshot jumped from `84,710 KB` / `~82.7 MB` (`Native Heap: 4,976 KB`) in early v1.1 to `148,213 KB` (`Native Heap: 85,328 KB`, `Java Heap: 13,476 KB`) in `v1.4.0`, and `337,903 KB` during live indexing in `v1.4.1`).
2. **Additional Bundled Native Libraries (`v1.1+ -> v1.4`):**
   - Adding `mlkit:image-labeling:17.0.9` and `mlkit:barcode-scanning:17.3.0` (`ADR-026`) increased mapped native shared objects (`libmlkitcommonpipeline.so`, `libbarhopper_v3.so`) initialized on worker start.
3. **Eager Coil 3 Memory Cache + Home Hero Visuals:**
   - `RecallApplication.newImageLoader()` allocates up to `20%` of heap (`maxSizePercent(context, 0.20)`) for Compose thumbnails, while `HomeScreen` `v1.4` introduced `MemoryCommandHeroCard` + `MemoryCoverageRing` Canvas + `CollectionsSpotlightStrip`.

---

## 3. Audit Findings Matrix (Classified by Severity)

### Critical / High Findings

| ID | Severity | Area | Evidence & Root Cause | Proposed Remediation | Verification Procedure |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`AUD-201`** | **High** | AI Thread Safety | `@InferenceDispatcher` uses `Dispatchers.Default.limitedParallelism(2)` ([DispatchersAndTime.kt#L52](../core/common/src/main/kotlin/com/recall/app/core/common/DispatchersAndTime.kt#L52)), yet [LiteRtTextEmbedder.kt#L63-L120](../core/ai/src/main/kotlin/com/recall/app/core/ai/LiteRtTextEmbedder.kt#L63-L120) shares a single `org.tensorflow.lite.Interpreter` without an inference `Mutex`. Concurrent user search + worker indexing/reindexing invokes `runForMultipleInputsOutputs` concurrently (unsafe in TFLite/LiteRT). | Guard interpreter invocation with a dedicated `Mutex` (or serialize inference per interpreter slot) and pool/reuse direct `ByteBuffer`s; move scheduling into Phase 26 Adaptive AI Runtime. | Multi-coroutine concurrency stress test firing simultaneous `embed()` calls on `LiteRtTextEmbedder`. |
| **`AUD-202`** | **High** | Volatile Vector Index & O(N²) Snapshot | [InMemoryVectorIndex.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/InMemoryVectorIndex.kt#L59-L162) exists only in volatile JVM RAM, reloading from SQLite on cold start, misses content hash / model-space equality (`entryCount()` check alone at [SearchRepositoryImpl.kt#L168](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/SearchRepositoryImpl.kt#L168)), and rebuilds `flatSnapshot` from scratch on every single `upsertForScreenshot` ($O(N^2)$ churn during bulk imports). | Phase 16: Introduce persistent memory-mapped / versioned quantized vector index (`MemoryIndexManager`) with incremental append/tombstones, atomic generation swap/rollback, and separate model-space namespaces. | Crash-recovery + persistence instrumentation tests verifying index reloads in `< 50 ms` without full SQLite vector scan. |
| **`AUD-203`** | **High** | Security / Vault Exposure | 1) [VaultRepositoryImpl.kt#L76-L88](../core/media/src/main/kotlin/com/recall/app/core/media/VaultAndBatchRepositoryImpl.kt#L76-L88) encrypts the original file to `vault/<id>.enc` **but leaves the plaintext WebP thumbnail (`thumbnailPath`), `ocr_documents`, `ocr_blocks`, `extracted_entities`, and `screenshot_fts` unencrypted on disk**. 2) [MainActivity.kt#L297-L303](../app/src/main/kotlin/com/recall/app/MainActivity.kt#L297-L303) enables `FLAG_SECURE` only on `CollectionDetail(SENSITIVE_INFO)` and `PrivacySecurity`, **not** when inspecting vaulted/sensitive items in `LensDetail`. | Phase 25: Delete/encrypt plaintext thumbnails on vaulting, partition/encrypt derived vault metadata, require biometric auth when decrypting vaulted payloads, and enable `FLAG_SECURE` dynamically whenever `LensDetail` renders a sensitive/vaulted memory. | Security regression tests + filesystem scan confirming 0 plaintext thumbnails/text leakage for vaulted memories. |
| **`AUD-204`** | **High** | Ingestion Scalability & Graph Thrashing | 1) [PostOcrPipelineCoordinator.kt#L75](../core/media/src/main/kotlin/com/recall/app/core/media/PostOcrPipelineCoordinator.kt#L75) runs full `memoryGraphRepository.recomputeClusters()` after **every single screenshot**. 2) [MediaIngestionCoordinatorImpl.kt#L94-L127](../core/media/src/main/kotlin/com/recall/app/core/media/MediaIngestionCoordinatorImpl.kt#L94-L127) enqueues 1 WorkManager job per pending ID individually (`N` WorkManager DB rows). 3) No durable stage state machine between `INDEXED` commit and post-OCR follow-ups. | Phase 16 + 20: Explicit durable stage state machine (`DISCOVERED -> AUTHORIZED -> DECODED -> OCR_DONE -> ENTITIES_DONE -> EMBEDDED -> CLASSIFIED -> PUBLISHED -> GRAPH_UPDATED`), debounced/incremental neighborhood graph updates, and bounded batch workers. | Kill-switch / process-death recovery tests across stages + 3,000-item ingestion throughput profiling. |

### Medium & Architectural Gap Findings

| ID | Severity | Area | Evidence & Root Cause | Proposed Remediation | Verification Procedure |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`AUD-205`** | **Medium** | Cold-Start Startup Bloat | [RecallApplication.kt#L71-L82](../app/src/main/kotlin/com/recall/app/RecallApplication.kt#L71-L82) runs 7 async startup sweeps + `syncNow()` simultaneously on startup, causing ~`148 MB` cold PSS (`v1.4.0`) and `337 MB` active PSS (`v1.4.1`). | Phase 16 & 26: Defer backfill/sync sweeps past first frame (`PostStartupCoordinator`) with thermal/battery gating and lazy model init. | Macrobenchmark `StartupTimingMetric` + `dumpsys meminfo` cold-idle comparison targeting `< 120 MB` PSS. |
| **`AUD-206`** | **Medium** | Reactive Cleanup Recompute | [DuplicateRepositoryImpl.kt#L62-L79](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/DuplicateRepositoryImpl.kt#L62-L79) observes all `cleanupRows` (`LIMIT 2000`) & re-hydrates overview on every `screenshots` table mutation. | Scope cleanup observation to `RecallCleanScreen` active lifecycle + pre-computed group summaries. | Unit/UI profiling checking zero DB recomputes when Clean screen is closed. |
| **`AUD-207`** | **Medium** | Multimodal Vision Gap | Current visual search (`VisualSimilarityScorer` + `MlKitVisionAnalyzer` labels/HSV color + `chunk_index = -2` MiniLM text) cannot do true open-vocabulary cross-modal image-text retrieval (*"mountains and lake"* with zero labels). | Phase 17: Benchmark commercial-licensed quantized dual-encoder (MobileCLIP-S0/S1/SigLIP) offline in LiteRT before integration. | Held-out multimodal `Recall@10` / `nDCG@10` ablation vs v1.4 baseline + NPU/CPU latency benchmark. |
| **`AUD-208`** | **Medium** | Multilingual Coverage | `MlKitOcrEngine` handles Latin + Devanagari; Bengali (`bn`) & regional numerals/transliterations lack dedicated OCR routing & cross-lingual retrieval evaluation (`LIM-001`). | Phase 18: Evaluate offline Tesseract/PaddleOCR/ML Kit script routing for Bengali + multilingual MiniLM/E5 benchmark + Indian currency/date canonicalizer. | Bengali/Hindi/Mixed CER, WER, and EN->BN cross-lingual Recall@10 tests. |
| **`AUD-209`** | **Medium** | Scope Restrictions | Recall v1.x supports only `image/*` screenshots/photos (no multi-page PDFs, shared URLs/notes, or workspaces yet). | Phase 16 + 23: Generalized `MemoryItem` domain/DB abstraction supporting multi-page PDFs (`PdfRenderer`/text extraction), local URL bookmarks, text notes, and Workspaces. | Integration & fuzz tests over malformed PDFs, oversized documents, and Share intents. |
| **`AUD-210`** | **Medium** | CI/CD Supply Chain | [.github/workflows/android-ci.yml](../.github/workflows/android-ci.yml) lacks Gradle dependency checksum verification (`verification-metadata.xml`), SBOM, secret scanning, schema diff guard, and emulator instrumentation run. | Phase 32: Add dependency locking/verification, schema compatibility test, ELF 16 KB check, and license/SBOM verification step. | CI workflow dry-run & verification gate pass. |
| **`AUD-211`** | **Medium** | UI / Ask Recall Honesty | [AskRecallScreen.kt](../feature/ask/src/main/kotlin/com/recall/app/feature/ask/AskRecallScreen.kt) shows `ConfidenceBadge` tiers based on fixed heuristics rather than calibrated precision thresholds; persistent conversation state is lost on process restart (`ViewModel` only). | Phase 19: Explicit bounded RAG pipeline (`QueryUnderstanding -> Plan -> Evidence -> Verify -> Abstain`), claim-level citations, calibrated confidence tiers, and opt-in lock-cleared thread persistence. | Curated critical QA suite (`0` unsupported claims) + lock-clearing test. |

### Low / Documentation Sync Findings

| ID | Severity | Area | Evidence & Root Cause | Proposed Remediation | Verification Procedure |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`AUD-212`** | **Low** | Version Attribution Stale | [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md#L3) still header-tags `1.1.0`; Screen 17 (`SettingsScreens.kt`) static notice text needs synchronization with any new Recall 2.0 libraries/models added in Phases 16–32. | Update attribution pipeline and verify via Screen 17 + CI license audit before release. | Automated dependency-to-notice cross-check. |
| **`AUD-213`** | **Low** | Operator Release Blockers | From [KNOWN_ISSUES.md](../docs/KNOWN_ISSUES.md): public Privacy Policy URL hosting, upload keystore config, Play Photo & Video permissions declaration, and Python `ml-eval/` host execution (`ENV-002`) remain operator/release tasks. | Track cleanly in Risk Register & Phase 32 release checklist; do not fabricate Play approval. | Phase 32 submission gate checklist. |

---

## 4. Baseline File-Level Inventory Summary

- **Gradle Modules:** `22` (`:app`, `10` `:core:*`, `11` `:feature:*`).
- **Database Version:** `RecallDatabase` `v2` (`16` entities + `screenshot_fts` FTS4, explicit `MIGRATION_1_2` verified on API 36 device & emulator).
- **CI Workflows:** `.github/workflows/android-ci.yml` (`ktlintCheck`, `detekt`, unit tests, `assembleDebug`, `bundleRelease`, `lintDebug`, manifest permission grep).
- **Signing & Secrets:** Zero hardcoded secrets found; release signing intentionally reads uncommitted `keystore.properties` or `RECALL_RELEASE_*` environment variables.
