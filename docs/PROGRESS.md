# Project Progress Log — Recall

> **Current Phase:** Phase 19 Complete -> Entering Phase 20 Recall Brain: Personal Knowledge Graph 3.0 (`feat/recall-2.0`, base `6218834`)  
> **Last Updated:** 2026-12-15  
> **Workspace:** `c:\Users\rikde\Desktop\recall v2`  
> **GitHub Remote:** `https://github.com/Debarghya1508/Recall-Version-2`

---

## 1. Phase Status Overview

| Phase | Title | Status | Gate Notes |
| :--- | :--- | :--- | :--- |
| **Phase 0** | Product Specification & Engineering Planning | **Completed** | All 16 spec docs authored; toolchain installed; GitHub connected |
| **Phase 1** | Project Initialization & Architecture | **Completed** | 22-module Gradle project, Room v1, Hilt, CI |
| **Phase 2** | Premium UI/UX & Design System | **Completed** | Material 3 Dark/Light tokens, adaptive nav shell, all 17 screens, Compose UI & VM tests |
| **Phase 3** | Screenshot Ingestion & Offline OCR | **Completed** | Automatic MediaStore All-Photos (`ADR-025`) & Screenshot discovery + ContentObserver, Photo Picker, Share Intent, Demo Seeder, SHA-256 dedup, WorkManager + ML Kit Latin/Devanagari OCR |
| **Phase 4** | Semantic Embeddings & Vector Indexing | **Completed** | Bundled `all-MiniLM-L6-v2-int8.tflite` + `vocab.txt`, LiteRT `1.4.2`, WordPiece + `TextChunker`, Int8 Room blobs + `InMemoryVectorIndex`, `ReindexEmbeddingsWorker` |
| **Phase 5** | Hybrid Retrieval & Intelligent Search | **Completed** | `QueryParser`, field-weighted BM25 `LexicalScorer`, `ConstraintMatcher`, `HybridRanker` RRF + guardrails, `SearchRepositoryImpl`, `SearchResultsViewModel` + UI |
| **Phase 6** | Smart Collections & Categorization | **Completed** | `RuleHybridCategoryClassifier` (12 categories, Macro-F1 tested), `CollectionRepositoryImpl`, `ScreenshotCategoryHelper`, `ClassifyBackfillWorker`, Favorites, Custom Collections, locked overrides & sensitive preview masking |
| **Phase 7** | Recall Lens, Entity Extraction & Smart Actions | **Completed** | `RegexContextualEntityExtractor` (11 entity types, confidence tiers & provenance), `EntityBackfillWorker`, exact `ContentScale.Fit` `RecallLensOverlay` zoom/tap geometry, user-confirmed smart actions |
| **Phase 8** | Intelligent Reminders (Recall Remind) | **Completed** | `ReminderSuggestionGenerator`, dual inexact `AlarmManager` + `WorkManager` `ReminderSchedulerImpl` (no `USE_EXACT_ALARM`), DB-status dedup, sensitive notification redaction, `BootAndTimezoneReceiver`, Screen 11 & Lens quick-remind |
| **Phase 9** | Ask Recall & Connected Memories | **Completed** | Deterministic `AskRecallEngineImpl` + `AskRecallAmountHelper` (deduped sums, conflict safety gates, `blockId` citations into Recall Lens) and `MemoryGraphEngine` / `MemoryGraphRepositoryImpl` (weighted graph, anti-merge guardrails, persistent `rejected_memory_pairs`) |
| **Phase 10** | Visual Search & Duplicate Detection | **Completed** | `AndroidPerceptualHasher` (`dHash` + zero-mean `pHash`), `DuplicateDao` + `DuplicateFinder` (receipt-template guardrails for distinct `TXN_ID`/`AMOUNT`/`DATE`, clutter detection), Screen 14 `RecallCleanScreen` with `MediaStore.createDeleteRequest` consent, [Phase 10B Memo](PHASE10B_VISUAL_SEARCH_MEMO.md) |
| **Phase 11** | Privacy, Security & Biometric Protection | **Completed** | `AppLockManager` (`0s`/`60s`/`300s` timeouts) + `BiometricAuthHelper`, `FLAG_SECURE` + opaque `BiometricLockOverlay`, hardened `LogRedactor`, `AesGcmPayloadCodec` + `KeystoreManager` wipe, double-confirm `DuplicateDao.wipeAllTables()` + DataStore/vector reset |
| **Phase 12** | AI/ML Evaluation & Performance Optimization | **Completed** | `VectorBlobCodec` 4x loop unrolling + zero-lock `InMemoryVectorIndex` snapshot, `app/src/main/baseline-prof.txt`, `ml-eval/` Python zero-leakage harness, Kotlin `ScaleAndEvaluationBenchmarkTest` (`100–10k` items, `6.66 ms` vector P95 / `9.45 ms` hybrid P95 on JVM), [PERFORMANCE.md](PERFORMANCE.md) updated |
| **Phase 13** | Comprehensive Testing & Independent Code Audit | **Completed** | [AUDIT_REPORT.md](AUDIT_REPORT.md); `91/91` JVM & Robolectric tests across 41 suites, `ktlintCheck` + `detekt` + `lintDebug` + `compileReleaseKotlin` green; TalkBack `CustomActions`, `48.dp` touch target, Screen 17 licenses & R8 ProGuard keep rules fixed |
| **Phase 14** | Release Engineering & Play Store Preparation | **Completed** | Release R8 `.aab` (`52.98 MB` / `~30.48 MB` `arm64-v8a` payload), all 8 64-bit `.so` ELF `PT_LOAD 0x4000` aligned, Play signing config, [PRIVACY_POLICY.md](PRIVACY_POLICY.md), [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md) + Screen 17 offline notices, [PLAY_STORE.md](PLAY_STORE.md) submission packet |
| **Phase 15** | Recall 2.0 Baseline Audit & Planning | **Completed** | Audited commit `6218834` (`112/112` unit tests across `47` suites, `82.53 MB` `.aab`); authored [RECALL_2_BASELINE_AUDIT.md](RECALL_2_BASELINE_AUDIT.md), [RECALL_2_MASTER_PLAN.md](RECALL_2_MASTER_PLAN.md), [RECALL_2_ARCHITECTURE.md](RECALL_2_ARCHITECTURE.md), [RECALL_2_RISK_REGISTER.md](RECALL_2_RISK_REGISTER.md), [RECALL_2_ACCEPTANCE_CRITERIA.md](RECALL_2_ACCEPTANCE_CRITERIA.md) |
| **Phase 16** | Recall Core: Persistent Memory Infrastructure | **Completed** | Unified `MemoryItem` + Room `MIGRATION_2_3`, checksummed versioned binary `PersistentQuantizedVectorEngine` + `VectorIndexUpdater`, `LiteRtTextEmbedder` mutex, 9-stage durable pipeline + pause/resume/thermal/debounce, `124` unit tests (`60` suites) + `9/9` physical `CPH2737` androidTests; [QUALIFICATION_PERSISTENT_INDEX.md](QUALIFICATION_PERSISTENT_INDEX.md) |
| **Phase 17** | Recall Vision: True Multimodal Intelligence | **Completed** | Audited optional `VisionEmbeddingProvider` + `ModelLicenseRegistry`, isolated multimodal vector RRF fusion, `DominantColorAnalyzer` dark/light bg + visual attr search, `DocumentLayoutAnalyzer` (7 layouts + provenance), `BreakIterator` Unicode-safe `TextChunker`, Room `MIGRATION_3_4` (`4.json`), `133` unit tests (`62` suites) + `10/10` physical `CPH2737` androidTests; [QUALIFICATION_MULTIMODAL_VISION.md](QUALIFICATION_MULTIMODAL_VISION.md) |
| **Phase 18** | Multilingual Intelligence Engine | **Completed** | Script router (`BENGALI`/`DEVANAGARI`/`LATIN` honest status + SPI), `\p{M}` Indic tokenization fix, Devanagari/Bengali->Roman transliteration & bilingual query/FTS bridge, Indian lakh/crore/numeral/month/ambiguous-date normalization (`rawValue` preserved), `140` unit tests (`64` suites) + `10/10` physical `CPH2737` androidTests; [QUALIFICATION_MULTILINGUAL.md](QUALIFICATION_MULTILINGUAL.md) |
| **Phase 19** | Recall Intelligence: Advanced Local RAG | **Completed** | Modular RAG contracts, bounded retrieval loop (`2` steps, `1500 ms` deadline), `PromptInjectionSanitizer`, `BigDecimal` multi-doc comparison & `contentDateMs` latest-value synthesis, `DefaultCitationValidator`, 3-tier `TieredLocalGenerationProvider`, lock-state conversation wipe, `153` unit tests (`66` suites) + `10/10` physical `CPH2737` androidTests; [QUALIFICATION_LOCAL_RAG.md](QUALIFICATION_LOCAL_RAG.md) |
| **Phase 20** | Recall Brain: Personal Knowledge Graph 3.0 | **Next** | Typed temporal knowledge graph nodes/edges, conservative entity resolution, incremental neighborhood updates, rejected-edge persistence, viewport culling |

---

## 1D. Recall 2.0 Phase 19 Verification Results (`ADR-034`, Observed)

- **Capabilities Implemented:**
  - **Modular Bounded RAG Contracts (`:core:model`, `:core:retrieval`):** Added [RagModels.kt](../core/model/src/main/kotlin/com/recall/app/core/model/RagModels.kt), extended `QaEvidence`/`QaResponse`/`AskRecallEngine` cleanly, and implemented [RagPipelineStages.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/RagPipelineStages.kt) (`DefaultConversationContextResolver`, `DefaultQueryDecomposer`, `DefaultCitationValidator`), [BoundedEvidenceRetriever.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/BoundedEvidenceRetriever.kt), [RagMultiDocSynthesizer.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/RagMultiDocSynthesizer.kt), and updated [AskRecallEngineImpl.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/AskRecallEngineImpl.kt) + `BigDecimal` financial sums in [AskRecallAmountHelper.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/AskRecallAmountHelper.kt).
  - **Prompt Security & 3-Tier Local Generation (`:core:ai`):** Created [PromptInjectionSanitizer.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/PromptInjectionSanitizer.kt) and [TieredLocalGenerationProvider.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/TieredLocalGenerationProvider.kt) (`ESSENTIAL` / `ENHANCED` / commercial SPDX-gated external `ADVANCED` pack slot).
  - **Conversational Privacy & Citation UI (`:feature:ask`):** Wired `AppLockManager.isLocked` into [AskRecallViewModel.kt](../feature/ask/src/main/kotlin/com/recall/app/feature/ask/AskRecallViewModel.kt) to cancel active generation and wipe threads/responses on lock; updated [AskRecallScreen.kt](../feature/ask/src/main/kotlin/com/recall/app/feature/ask/AskRecallScreen.kt) with interactive cancellation, tier metadata, resolved context hint, conflict banners, and page-aware lens citations.
- **Automated Verification (`.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon` -> `BUILD SUCCESSFUL` in `3m 46s`):**
  - **`153` unit & Robolectric tests across `66` suites (`0` failures, `0` skipped, `0` errors)** — including `PromptInjectionSanitizerAndGenerationTest` (`5/5`), `ModularRagEngineTest` (`7/7`), and `AskRecallViewModelTest` (`2/2`).
  - **Physical `OPPO CPH2737` (`arm64-v8a`, Android 16) Instrumentation Gate (`10/10` passed, `0` failures, `0` skipped):** `:core:database` `7/7`, `:core:ai` `2/2`, `:core:retrieval` `1/1` (post-cooldown standalone verification; transient `Thermal Status: 1` `1691 ms` / `1979 ms` spikes recorded honestly in [QUALIFICATION_LOCAL_RAG.md](QUALIFICATION_LOCAL_RAG.md)).
  - **Release `.aab` & Manifest Audit:** `app-release.aab` = `86,674,078` bytes (`~82.66 MiB`), **0** forbidden network/alarm permissions.
  - **Honest Blockers Recorded:** Python `ml-eval/rag_benchmark.py` execution is `Blocked (ENV-002)`; `ADVANCED` generative weights remain an unbundled external optional slot.

---

## 1C. Recall 2.0 Phase 18 Verification Results (`ADR-033`, Observed)

- **Capabilities Implemented:**
  - **Script Detection & Extensible OCR Routing (`:core:model`, `:core:ai`):** Extended `OcrScript` (`LATIN`, `DEVANAGARI`, `BENGALI`, `OTHER_UNSUPPORTED`), added [ScriptOcrRouter.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/ScriptOcrRouter.kt) (`OptionalScriptRecognizer` SPI + `NoOpBengaliOcrFallback` + explicit capability table), and wired per-block mixed-script detection cleanly into [MlKitOcrEngine.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/MlKitOcrEngine.kt).
  - **Offline Cross-Script & Romanized Bridge (`:core:ai`, `:core:retrieval`, `:core:media`, `ml-eval/`):** Created [MultilingualTranslationTable.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/MultilingualTranslationTable.kt) and [IndianMultilingualNormalizer.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/IndianMultilingualNormalizer.kt); fixed Unicode combining mark (`\p{M}`) word boundaries in [QueryParser.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/QueryParser.kt) and [LexicalScorer.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/LexicalScorer.kt); augmented FTS indexing in [IndexScreenshotWorker.kt](../core/media/src/main/kotlin/com/recall/app/core/media/IndexScreenshotWorker.kt); registered Apache-2.0/MIT multilingual embedder candidates in `ModelLicenseRegistry` + authored `ml-eval/multilingual_benchmark.py` and `ml-eval/test_multilingual.py`.
  - **Indian Contextual Normalization (`:core:ai` + `:core:retrieval`):** Updated [RegexContextualEntityExtractor.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/RegexContextualEntityExtractor.kt) and `QueryParser` for lakh/crore/hazaar multipliers, regional digits (`०-९`, `০-৯`), Hindi/Bengali months & PNR/UTR labels, and explicit slash-date disambiguation (`ConfidenceLevel.MEDIUM` on ambiguous dates) while keeping `rawValue` untouched.
- **Automated Verification (`.\gradlew.bat ktlintFormat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon` -> `BUILD SUCCESSFUL`, 2159 tasks):**
  - **`140` unit & Robolectric tests across `64` suites (`0` failures, `0` skipped, `0` errors)** — including `MultilingualAndIndianNormalizerTest` and `MultilingualRetrievalTest`.
  - **Physical `OPPO CPH2737` (`arm64-v8a`, Android 16) Instrumentation Gate (`10/10` passed, `0` failures, `0` skipped):** `:core:database` `7/7`, `:core:ai` `2/2`, `:core:retrieval` `1/1`.
  - **Release `.aab` & Manifest Audit:** `app-release.aab` = `86,615,868` bytes (`82.60 MB`), **0** forbidden permissions.
  - **Honest Blockers Recorded:** Python `ml-eval/multilingual_benchmark.py` execution is `Blocked (ENV-002)`; bundled OCR bitmap support remains Latin + Devanagari only unless an optional licensed Bengali OCR pack is provisioned.

---

## 1B. Recall 2.0 Phase 17 Verification Results (`ADR-032`, Observed)

- **Capabilities Implemented:**
  - **Multimodal Vision Engine (`:core:model`, `:core:ai`, `ml-eval/`):** [MultimodalModels.kt](../core/model/src/main/kotlin/com/recall/app/core/model/MultimodalModels.kt), [VisionEmbeddingEngine.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/VisionEmbeddingEngine.kt) (`ModelLicenseRegistry` + `VisionPreprocessor` + `LiteRtClipDualEncoder`), plus offline benchmark/conversion scripts `ml-eval/multimodal_benchmark.py` and `ml-eval/test_multimodal.py`.
  - **Layout-Aware Document Processing & Unicode-Safe Chunking (`:core:ai`, `:core:database`):** [DocumentLayoutAnalyzer.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/DocumentLayoutAnalyzer.kt) (`RECEIPT_INVOICE`, `TICKET_BOARDING_PASS`, `ACADEMIC_DOCUMENT`, `EXAM_NOTICE`, `PRODUCT_INFO`, `CONVERSATION`, `STRUCTURED_TABLE` + `BlockRegionRole` + provenance-bound `DocumentFieldPair`), `BreakIterator` grapheme-safe & page-aware [TextChunker.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/TextChunker.kt), Room `v4` `MIGRATION_3_4` + [4.json](../core/database/schemas/com.recall.app.core.database.RecallDatabase/4.json).
  - **Visual Reasoning, Attributes & Page Continuity (`:core:ai`, `:core:retrieval`, `:core:media`):** [DominantColorAnalyzer.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/DominantColorAnalyzer.kt) border background polarity detection, [QueryParser.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/QueryParser.kt) visual attribute parsing, [HybridRanker.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/HybridRanker.kt) & [SearchRepositoryImpl.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/SearchRepositoryImpl.kt) isolated `WEIGHT_VISUAL_SEMANTIC` RRF branch + visual attribute boosts, [VisualSimilarityScorer.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/VisualSimilarityScorer.kt) document page continuity scorer, and [IndexScreenshotWorker.kt](../core/media/src/main/kotlin/com/recall/app/core/media/IndexScreenshotWorker.kt) integration.
- **Automated Verification (`.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon` -> `BUILD SUCCESSFUL`, 2031 tasks):**
  - **`133` unit & Robolectric tests across `62` suites (`0` failures, `0` skipped, `0` errors)** — including `MultimodalAndDocumentLayoutTest` and `MultimodalSearchAndContinuityTest`.
  - **Physical `OPPO CPH2737` (`arm64-v8a`, Android 16) Instrumentation Gate (`10/10` passed, `0` failures, `0` skipped):** `:core:database` `7/7` (incl. `v1->v4` & standalone `MIGRATION_3_4`), `:core:ai` `2/2`, `:core:retrieval` `1/1`.
  - **Release `.aab` & Manifest Audit:** `app-release.aab` = `86,605,249` bytes (`82.59 MB`), **0** network or exact-alarm permissions.
  - **Honest Blockers Recorded:** Python `ml-eval/multimodal_benchmark.py` execution is `Blocked (ENV-002: Python runtime not installed)`; real `.tflite` CLIP vision inference awaits user-provisioned/Play-Asset-Delivery pack so core `.aab` stays compact.

---

## 1A. Recall 2.0 Phase 16 Verification Results (`ADR-031`, Observed)

- **Architectural & Core Upgrades Implemented:**
  - **Unified Memory Model (`:core:model`):** [UnifiedMemoryModels.kt](../core/model/src/main/kotlin/com/recall/app/core/model/UnifiedMemoryModels.kt) (`MemoryType`, 9-stage `IngestionStage`, `MemoryPermissionState`, `ModelProvenance`, `MemoryItem`, `VectorIndexUpdater`).
  - **Non-Destructive Room `v3` (`:core:database`):** Additive `MIGRATION_2_3` (`memory_type`, `pipeline_stage`, `operation_id`, `retry_count`, `stage_updated_at_ms`), exported schemas `1.json`/`2.json`/`3.json`, `VaultAndBatchDao` pipeline stage & stale-claim recovery queries.
  - **Persistent Versioned Vector Index (`:core:retrieval`):** `VectorIndexEngine` + [PersistentQuantizedVectorEngine.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/PersistentQuantizedVectorEngine.kt) (`CRC32` generation binaries, delta log, persisted tombstones, atomic `CURRENT`/`PREVIOUS` pointer swaps, rollback, model-space isolation, Room oracle rebuild) + [HnswVectorEvaluator.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/HnswVectorEvaluator.kt) + [RetrievalVectorIndexUpdater.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/RetrievalVectorIndexUpdater.kt).
  - **Thread-Safe Embedder & Durable Ingestion (`:core:ai`, `:core:media`, `:core:datastore`, `:app`):** `LiteRtTextEmbedder` `inferenceMutex` + reusable direct buffers; `IngestionStageTracker` (pause/resume, `THERMAL_STATUS_SEVERE` throttling, stale claim recovery); `PostOcrPipelineCoordinator` (`2,500 ms` coalesced graph recompute + `VectorIndexUpdater` publication); `RecallApplication` post-first-frame sweep deferral (`2,200 ms`).
- **Automated Verification (`.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon` -> `BUILD SUCCESSFUL`, 2031 tasks):**
  - **`124` unit & Robolectric tests across `60` suites (`0` failures, `0` skipped, `0` errors)** — including `VectorIndexEngineTest` (`3/3`: persistence/compaction/rollback, model isolation + concurrent writes, 1,000-vector comparison: `exactBuildMs = 23.46 ms`, `hnswBuildMs = 1274.76 ms`, `hnswRecallAt10 = 0.985`) & `PostOcrPipelineCoordinatorTest`.
  - **Physical `OPPO CPH2737` (`arm64-v8a`, Android 16) Instrumentation Gate (`9/9` passed, `0` failures, `0` skipped):**
    - `:core:database:connectedDebugAndroidTest`: `6/6` passed (incl. `MIGRATION_1_2` + `MIGRATION_2_3`, standalone `MIGRATION_2_3`, stale claim recovery, 3,000-row `CursorWindow` test).
    - `:core:ai:connectedDebugAndroidTest`: `2/2` passed (semantic ordering + 8-way concurrent `LiteRtTextEmbedder` stress test).
    - `:core:retrieval:connectedDebugAndroidTest`: `1/1` passed (`HybridSearchBenchmarkTest`).
  - **Release Bundle & Manifest Audit:** `app-release.aab` = `86,577,670` bytes (`82.57 MB`); merged release `AndroidManifest.xml` verified **0** network (`INTERNET` / `ACCESS_NETWORK_STATE`) or exact-alarm permissions.

---

## 2. v1.4.1 (`ADR-030`) Crash Fix & Scaling Verification (Observed)

- **Root Cause Eliminated:** Deobfuscated `OPPO CPH2737` crash (`ScreenshotDao_Impl.observeIncompleteJobs$lambda$0` throwing `IllegalStateException: Couldn't read row 979, col 0 from CursorWindow`) caused by unbounded `SELECT * FROM screenshots` cursors exceeding Android's `2 MB` `CursorWindow` ceiling at ~980 queued/indexed photos.
- **Fixes Applied (`:core:database`, `:core:media`, `:core:retrieval`, `:feature:home`, `:app`):**
  - Replaced Home & Job Flow `SELECT *` queries with scalar aggregates (`observeHomeMetrics`, `observeIncompleteJobsCount`), slim projections (`ScreenshotSummaryRow`, `IncompleteJobRow`), bounded `LIMIT`s across `ScreenshotDao` / `CollectionDao` / `DuplicateDao`, and `1000`-row paged `loadIndexedEmbeddingsPage` loading in `InMemoryVectorIndex` & `MemoryGraphRepositoryImpl`.
  - Bumped `versionCode = 5`, `versionName = "1.4.1"`.
- **Full v1.4.1 Gradle & Physical `OPPO CPH2737` Verification:**
  - `.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:assembleRelease :app:bundleRelease lintDebug` + sequential `connectedDebugAndroidTest` across `:core:database`, `:core:ai`, and `:core:retrieval` -> **`BUILD SUCCESSFUL`** (exit `0`).
  - **`112` unit & Robolectric Compose UI tests across `47` suites (`0` failures, `0` skipped, `0` errors)**.
  - **`6` physical `OPPO CPH2737` instrumentation tests across `3` suites (`0` failures)**: `LiteRtTextEmbedderTest` (`1/1`, `1.284s`), `ScreenshotDaoTest` incl. **3,000-row `CursorWindow` stress test** + `MIGRATION_1_2` (`4/4`, `10.096s`), `HybridSearchBenchmarkTest` (`1/1`, `11.77s`).
  - Live update (`install -r`) over existing `OPPO CPH2737` gallery DB: Cold start `804 ms` (`WaitTime: 833 ms`), `TOTAL PSS: 337,903 KB` during background sync/indexing, **`0` `logcat *:E` errors**, **`0` crashes**.
  - `app-release.aab`: **`82.53 MB`** (`86,536,484` bytes across all 4 ABIs); `arm64-v8a`-filtered bundle entries incl. metadata: **`45.20 MB`** (`47,400,532` bytes), `versionCode="5"`, **0** forbidden permissions.

---

## 3. v1.4.0 (`ADR-029`) Verification Results (Observed)

- **Flagship UI/UX, Interactive Constellation, Multi-Turn Ask & Lens Upgrades:**
  - **Design System & Navigation Motion (`:core:ui`, `MainActivity.kt`):** Added animated prompt marquee & AI pill in `RecallSearchPill`, spring press scale + scrim + haptics in `ScreenshotGridCard`, Canvas `MemoryCoverageRing` + `PulseDotIndicator` (all respecting `LocalReducedMotion`), hairline-divided `RecallBottomBar` & crested `RecallNavigationRail`, rounded pulsing highlights in `RecallLensOverlay`, and `RecallNavHost` fade/scale transitions.
  - **Home Memory Command Center (`HomeScreen.kt`):** Added `MemoryCommandHeroCard` with live Canvas indexing coverage ring, `QuickIntelligenceRow` (`Ask AI` / `Memories` / `Remind` / `Clean`), `CollectionsSpotlightStrip`, and `RecentCapturesSection` (`All` / `Starred` / `7 Days` filters + `Rail` / `Grid` toggle).
  - **Interactive Memory Constellation (`MemoryConstellationCanvas.kt` + `ConnectedMemoriesScreen.kt`):** Added golden-angle `ConstellationLayoutEngine`, pinch/pan/tap graph Canvas with animated hub pulse, strength-weighted edges, cluster type filters, and `SelectedConstellationInspector` alongside `Constellation / Cards` switching.
  - **Multi-Turn Ask Recall & Spend Breakdown Bar (`AskRecallViewModel.kt` + `AskRecallScreen.kt`):** Added in-session multi-turn `conversationHistory` + `clearThread()`, thinking status banner, and an animated Canvas `SpendBreakdownCanvasBar` proportional category chart.
  - **Recall Lens Quick-Action Ribbon & Color Swatches (`ScreenshotDetailLensScreen.kt`):** Added horizontal `EntityQuickActionsRibbon` for 1-tap entity sheets and colored swatch indicators in Details, and bumped `versionCode = 4` / `versionName = "1.4.0"`.
- **Full v1.4.0 Gradle & Physical Hardware Gate (`OPPO CPH2737`, `arm64-v8a`, SDK 36):**
  - `.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:assembleRelease :app:bundleRelease lintDebug` + sequential `connectedDebugAndroidTest` across `:core:database`, `:core:ai`, and `:core:retrieval` -> **`BUILD SUCCESSFUL`** (exit `0`).
  - **`112` unit & Robolectric Compose UI tests across `47` suites (`0` failures, `0` skipped, `0` errors)**, including new `MemoryCoverageRing` UI test (`RecallComponentsUiTest.kt`) and `MemoryConstellationLayoutTest.kt`.
  - **`5` physical `OPPO CPH2737` instrumentation tests across `3` suites (`0` failures)**: `LiteRtTextEmbedderTest` (`1/1`, `2.539s`), `ScreenshotDaoTest` incl. `MIGRATION_1_2` (`3/3`, `1.543s`), `HybridSearchBenchmarkTest` (`1/1`, `6.616s`).
- **Release Bundle & Physical `OPPO CPH2737` Cold Start Profile:**
  - `app-release.aab`: **`82.53 MB`** (`86,533,852` bytes across all 4 ABIs); `base/assets` `24.28 MB`, `base/dex` `2.90 MB`, `base/lib/arm64-v8a` `12.20 MB`, `base/res` `0.15 MB` (`arm64-v8a`-filtered bundle entries incl. metadata: `45.20 MB`).
  - Merged release `AndroidManifest.xml`: `versionCode="4"`, **0** forbidden `<uses-permission>` declarations (`INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`).
  - Physical **`OPPO CPH2737`** R8 cold start: **`729 ms`** (`WaitTime: 772 ms`), `TOTAL PSS: 148,213 KB` (`Java Heap: 13,476 KB`, `Native Heap: 85,328 KB`), **`0` app crashes**.

---

## 4. v1.3.0 (`ADR-028`) Verification Results (Observed)

- **Intelligence, Memory Graph, Lens Export & Search Enhancements:**
  - **Ask Recall v2 (`QaIntentClassifier.kt` + `AskRecallEngineImpl.kt` + `AskRecallScreen.kt`):** Added `isListQuery` multi-item QA digests across up to 5 screenshots, `HAS_QR_BARCODE` filtering, broadened spend totals, `WIFI_CONFIG` / `QR_CODE` / `BARCODE` intent routing, structured `WIFI:S:...;P:...` credential formatting, one-tap answer copy with `SnackbarHost`, and new starter chips (`"What is my Wi-Fi password?"`, `"List all my PNRs"`).
  - **Connected Memories v2 (`MemoryGraphEngine.kt` + `MemoryGraphRepositoryImpl.kt`):** Added `UPI_ID` / `QR_CODE` / `BARCODE` edge matching and a `24h` `VISUAL_STORY_WEIGHT = 0.68f` visual-burst rule using `DominantColorAnalyzer.signatureSimilarity >= 0.85` or `>= 2` shared ML Kit `visualTags` to group even zero-text photos into `"<VisualTag> Moments"` `VISUAL_STORY` clusters.
  - **Recall Lens Markdown Note Digest (`LensNoteDigestFormatter.kt` + `ScreenshotDetailLensScreen.kt`):** Added pure offline `.md` knowledge note generation (`Copy Note (.md)` and `Share Note`) inside Details view.
  - **Search Time Windows, Home Sync & `v1.3.0` Release (`SearchResultsViewModel.kt` + `SearchScreens.kt` + `HomeScreen.kt` + `app/build.gradle.kts`):** Added `SearchTimeWindow` (`ALL_TIME`, `LAST_7_DAYS`, `LAST_30_DAYS`) filter chips, surfaced vaulted count & always-accessible top-bar `Sync` trigger in Home, and bumped `versionCode = 3` / `versionName = "1.3.0"`.
- **Full v1.3.0 Gradle & Physical Hardware Gate (`OPPO CPH2737`, `arm64-v8a`, SDK 36):**
  - `.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :core:database:connectedDebugAndroidTest :core:ai:connectedDebugAndroidTest :core:retrieval:connectedDebugAndroidTest :app:assembleRelease :app:bundleRelease lintDebug --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `2140` tasks, `3m 45s`).
  - **`110` unit & Robolectric tests across `46` suites (`0` failures, `0` skipped, `0` errors)**.
  - **`5` physical `OPPO CPH2737` instrumentation tests across `3` suites (`0` failures)**: `LiteRtTextEmbedderTest` (`1/1`, `1.573s`), `ScreenshotDaoTest` incl. `MIGRATION_1_2` (`3/3`, `1.673s`), `HybridSearchBenchmarkTest` (`1/1`, `11.24s`).
- **Release Bundle & Physical `OPPO CPH2737` Cold Start Profile:**
  - `app-release.aab`: **`82.39 MB`** (`86,396,938` bytes across all 4 ABIs); `base/assets` `24.28 MB`, `base/dex` `2.86 MB`, `base/lib/arm64-v8a` `12.20 MB`, `base/res` `0.15 MB` (`arm64-v8a`-filtered bundle entries incl. metadata: `45.07 MB`).
  - Merged release `AndroidManifest.xml`: `versionCode="3"`, **0** forbidden `<uses-permission>` declarations (`INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`).
  - Physical **`OPPO CPH2737`** R8 cold start: **`608 ms`** (`WaitTime: 623 ms`), `TOTAL PSS: 128,462 KB` (`Java Heap: 12,332 KB`, `Native Heap: 53,656 KB`), **`0` app crashes**.

---

## 5. v1.2.0 (`ADR-027`) Verification Results (Observed)

- **Duplicate Engine, Recall Clean UX & Production Hardening:**
  - **LSH Duplicate Engine (`DuplicateFinder.kt` + `DuplicateRepositoryImpl.kt`):** Replaced quadratic $O(N^2)$ pair scan with 8-band 16-bit LSH bucketing, EXIF-aware backfill decoding (`thumbnailPath` / `ImageDecoder`), `STRICT` / `BALANCED` / `BROAD` sensitivity tiers (`UserPreferencesRepository`), OCR/palette corroboration for recompressed/lightly cropped variants, `UPI_ID` / `QR_CODE` / `BARCODE` / `PHONE` & numeric OTP/order-ID conflict guardrails, and `Vaulted > Favorite > Entities > Resolution` keep-best ranking.
  - **Recall Clean UX (`RecallCleanScreen.kt` + `RecallCleanViewModel.kt`):** Added sensitivity chips (`Strict` / `Balanced` / `Broad`), one-tap `Select All Extras`, side-by-side `Compare Candidates` dialog with OCR excerpt, live byte savings inside `Remove (N • size)`, and dismissed group restore.
  - **MediaStore Reconciliation, Coil Tuning & Memory Fix:** Added full-scan deletion reconciliation (`MEDIA_UNAVAILABLE` / restored `AVAILABLE`), `SingletonImageLoader.Factory` (`20%` RAM + `64 MB` offline disk cache), `versionCode = 2` (`1.2.0`), ProGuard AI keeps, Settings `Library & Index Diagnostics` (`Sync Media Now` + `Trim Cache`), and fixed a `1.68 GB` real-device `Native Heap` / `JpegOal` contention spike via `Semaphore(1)` in [IndexScreenshotWorker.kt](../core/media/src/main/kotlin/com/recall/app/core/media/IndexScreenshotWorker.kt), `MAX_OCR_EDGE_PX = 1920`, and WorkManager `FixedThreadPool(2)`.
- **Full v1.2.0 Gradle & Physical Hardware Gate (`OPPO CPH2737`, `arm64-v8a`, SDK 36):**
  - `.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :core:database:connectedDebugAndroidTest :core:ai:connectedDebugAndroidTest :core:retrieval:connectedDebugAndroidTest :app:assembleRelease :app:bundleRelease lintDebug --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `2140` tasks, `4m 49s`).
  - **`107` unit & Robolectric tests across `45` suites (`0` failures, `0` skipped, `0` errors)**.
  - **`5` physical `OPPO CPH2737` instrumentation tests across `3` suites (`0` failures)**: `LiteRtTextEmbedderTest` (`1/1`, `1.92s`), `ScreenshotDaoTest` incl. `MIGRATION_1_2` (`3/3`, `1.159s`), `HybridSearchBenchmarkTest` (`1/1`, `12.716s`).
- **Release Bundle & Physical `OPPO CPH2737` Memory Profile:**
  - `app-release.aab`: **`82.38 MB`** (`86,382,371` bytes across all 4 ABIs); compressed `arm64-v8a` estimate **`~39.75 MB`** (`assets 24.28 + dex 2.86 + arm64 12.20 + res 0.40 MB`), `< 60 MB` Play target.
  - Merged release `AndroidManifest.xml`: `versionCode="2"`, `versionName="1.2.0"`, **0** forbidden `<uses-permission>` declarations (`INTERNET`, `ACCESS_NETWORK_STATE`, `USE_EXACT_ALARM`).
  - Physical **`OPPO CPH2737`** R8 cold start: **`756 ms`** (`WaitTime: 775 ms`), active-ingestion `Native Heap` reduced from **`1,687,956 KB`** (`1.68 GB`) to **`291,992 KB` (`~285 MB`)**, `TOTAL PSS: 428,065 KB` (`~418 MB`), **`0` `JpegOal` codec timeouts**, and **`0` app crashes**.

---

## 6. Full Power Pack (`ADR-026`, v1.1) Baseline Results (Observed)

- **Capabilities Shipped:**
  - **On-Device Vision AI & QR/Barcode Lens:** ML Kit Image Labeling (`17.0.9`) + Barcode/QR Scanning (`17.3.0`, extracting `QR_CODE`, `BARCODE`, `WIFI_CONFIG`, UPI/URL) + `DominantColorAnalyzer` HSV palette extraction + `chunk_index = -2` MiniLM visual vectors + `VisualSimilarityScorer` (**Find Similar** sheet in Recall Lens) + OCR `"Share"` action.
  - **Enhanced Retrieval & Spend Insights:** Bounded Damerau-Levenshtein typo tolerance (`"indgo" -> IndiGo`), scrollable filter & sort chips (`All Media`, `QR & Barcodes`, `Visual / Objects`, `Favorites`, `Amount ↓`), and `SpendAnalyticsEngine` powering `Ask Recall`'s offline **`SpendAnalyticsCard`** (`30d` / `90d` / `365d` totals, category chips, monthly trend).
  - **AES-256-GCM Private Vault, Batch UX & Home Widget:** App-private encrypted `vault/` storage (`VaultAndBatchRepositoryImpl` via Keystore AES-GCM + RAM-only Lens decryption + opt-in `MediaStore.createDeleteRequest` original removal, cleared cleanly in `wipeAllIndexData`), Home long-press multi-select (`Star` / `Sensitive` / `Remove`), and `RecallSearchWidgetProvider` deep-linking directly into `Search` and `Ask Recall`.
  - **Room Schema `v1 -> v2` (`MIGRATION_1_2`):** Added `visual_tags`, `dominant_colors`, `color_signature`, `is_vaulted`, `vault_encrypted_path` to `screenshots` and `visual_tokens` to `screenshot_fts`.
- **Instrumentation Schema, AI & Benchmark Gate (`OPPO CPH2737`, `arm64-v8a`, SDK 36 & API 36 Emulator):**
  - Caught and fixed a physical-device fuzzy-matching allocation regression in [LexicalScorer.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/LexicalScorer.kt) (`2,850 ms` -> `< 1,500 ms` budget via single-pass TF matrix and sparse-only zero-allocation edit distance).
  - `.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :core:database:connectedDebugAndroidTest :core:ai:connectedDebugAndroidTest :core:retrieval:connectedDebugAndroidTest :app:assembleRelease :app:bundleRelease lintDebug --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `2140` tasks, `4m 11s`):
    - **`101` unit & Robolectric tests across `45` suites (`0` failures, `0` skipped)**
    - **`5` physical `OPPO CPH2737` instrumentation tests across `3` suites (`0` failures)**: `LiteRtTextEmbedderTest` (`1/1`, `1.692s`), `ScreenshotDaoTest` incl. `MIGRATION_1_2` (`3/3`, `1.744s`), `HybridSearchBenchmarkTest` (`1/1`, `9.241s`).
- **Physical `OPPO CPH2737` R8 Cold Start & Release Artifacts:**
  - `app-release.aab`: **`81.73 MB`** (`85,702,284` bytes); compressed `arm64-v8a` single-ABI estimate **`~39.13 MB`**, within `< 60 MB` Play download target.
  - Physical **`OPPO CPH2737`** R8 cold start: **`894 ms`** (`WaitTime: 953 ms`), **`TOTAL PSS: 94,596 KB` (`~92.4 MB`)**, zero app crashes.
  - All **12** 64-bit ELF64 `.so` libraries (`arm64-v8a` & `x86_64`, including `libbarhopper_v3.so` & `libmlkitcommonpipeline.so`) verified **`min_p_align = 0x4000`**.
  - Merged release `AndroidManifest.xml`: zero `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM`.
- **Live R8 Walkthrough on API 36 16 KB Emulator (`emulator-5554`):**
  - Verified Widget deep-link intents (`--es recall_widget_dest search` / `ask`), typo-tolerant retrieval (`"indgo"` -> `IndiGo Flight Invoice`), textless color retrieval (`"blue"` -> `Colors: Blue, White`), Recall Lens `Visually Similar Photos` sheet + `Color` tags, `Ask Recall` **`Offline Spend Insights`** (`₹8,099 (4 txns)`, `Travel: ₹5,400`, `Payments & Finance: ₹2,699`), Home long-press Multi-Select (`1 Selected`, `Star`, `Sensitive`, `Remove`), live **AES-256-GCM Private Vault** (`Remove Gallery Original?` prompt with `Keep Both` / `Delete Gallery Copy`), and clean `logcat` (`0` crashes, `0` PII matches).

---

## 3. Phase 14 Verification Results (v1.0.0 Baseline Observed)

- **Release Engineering & Signing (`app/build.gradle.kts`):** `versionCode = 1`, `versionName = "1.0.0"`, R8 shrinking/resource shrinking enabled, ABI/density Play App Bundle splits enabled, `useLegacyPackaging = false`, and configuration-cache-safe Play upload signing (`RECALL_RELEASE_*` env vars or gitignored `keystore.properties` via [keystore.properties.example](../keystore.properties.example)).
- **License & Privacy Artifacts:** Resolved dependency coordinates from `:app:dependencies --configuration releaseRuntimeClasspath` exported to [open_source_licenses.txt](../app/src/main/assets/open_source_licenses.txt) (loaded on `Dispatchers.IO` inside Screen 17 `HelpAboutLicensesScreen`) + [THIRD_PARTY_LICENSES.md](../THIRD_PARTY_LICENSES.md) + [PRIVACY_POLICY.md](PRIVACY_POLICY.md) + [PLAY_STORE.md](PLAY_STORE.md).
- **Final Post-Walkthrough Build, Lint & Test Gate (`task-2821`):**
  `gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:assembleRelease :app:bundleRelease lintDebug --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `2038` tasks, `5m 20s`).
- **Automated Tests:** **`95` unit & Robolectric tests across 42 suites (`0` failures, `0` skipped)** + **`4` instrumentation tests across 3 device suites (`0` failures, `0` skipped)** on physical `OPPO CPH2737`.
- **Release Artifacts & Privacy Manifest Check:**
  - `app-release.aab`: **`52.98 MB`** (`55,554,502` bytes across all 4 ABIs + `baseline.prof` + `proguard.map`; compressed `arm64-v8a` base estimate **`~30.48 MB`**, < 60 MB target).
  - `app-release-unsigned.apk`: **`86.14 MB`** (`90,324,304` bytes universal all-ABI R8 release APK).
  - Merged release `AndroidManifest.xml`: `versionCode="1"`, `versionName="1.0.0"`, `allowBackup="false"`, declares `READ_MEDIA_IMAGES`, `READ_MEDIA_VISUAL_USER_SELECTED`, `READ_EXTERNAL_STORAGE (maxSdkVersion="32")`, `POST_NOTIFICATIONS`, `USE_BIOMETRIC`, `USE_FINGERPRINT`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `FOREGROUND_SERVICE` (`ADR-025`), with **zero** `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM` declarations.
- **Live Automatic All-Photos MediaStore Verification (`emulator-5554`, API 36, `google_apis_ps16k`):**
  - Clean-installed R8 APK (`TotalTime: 1306 ms`), tapped **`Enable Automatic Import & Start` -> `Allow all`**. Recall discovered and indexed all `5/5` existing MediaStore images across `Pictures/Screenshots/` (`auto_screen_ticket.png` + 3 receipt images) and `DCIM/Camera/` (`auto_camera_bill.jpg`) in `< 5s` (`Job IDs 1..5 -> SUCCESS`).
  - Live `ContentObserver` + `AutoSyncScreenshotsWorker` test: pushing `auto_wifi_note.png` into `DCIM/Camera/` triggered zero-click `IndexScreenshotWorker` (`Job ID 6 -> SUCCESS`) and cleanly re-armed `Job ID 7` (`APPEND_OR_REPLACE`, zero worker cancellations). Collections updated automatically (`Payments & Finance: 5`, `Travel: 1`, `Sensitive Information: 1` masked from public previews), and searching `"Apollo"` retrieved the Camera JPEG (`Apollo Pharmacy Invoice / Bill No: AP-9941 / Total Amount: Rs. 640.00`). Note: `OPPO CPH2737` was `unauthorized` on ADB during this pass, so updated auto-sync APK was verified on the API 36 emulator (`recall_api36_ps16k`).
- **16 KB Native `.so` Alignment Audit:** Direct ELF64 header inspection of every `.so` in `app-release.aab` (`arm64-v8a` & `x86_64`) verified `min_p_align = 0x4000` across all 8 64-bit native libraries (`libmlkit_google_ocr_pipeline.so`, `libtensorflowlite_jni.so`, `libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`).
- **End-to-End API 36 (`google_apis_ps16k`, 16 KB Kernel `getconf PAGESIZE = 16384`) R8 Walkthrough & Fixes:**
  - Fixed global `androidx.test:runner:1.7.0` (`libs.androidx.test.runner`) dependency in [build.gradle.kts](../build.gradle.kts) / [libs.versions.toml](../gradle/libs.versions.toml).
  - **`LiteRtTextEmbedderTest`** (`1/1`, `2.586s`), **`ScreenshotDaoTest`** (`2/2`), **`HybridSearchBenchmarkTest`** (`1/1`, `12.011s`) passed on `recall_api36_ps16k`.
  - Found and fixed 3 live UI/NLP bugs on R8 release walkthrough: first-run bottom nav `Home` tab reset (`navigateTopLevelTab` in [MainActivity.kt](../app/src/main/kotlin/com/recall/app/MainActivity.kt)), Home empty-state `"in Phase 3"` copy ([HomeScreen.kt](../feature/home/src/main/kotlin/com/recall/app/feature/home/HomeScreen.kt)), and contextual labeled amount fallback (`Amount: 1,485.00`, `Total Fare: 1,485.00` when OCR omits `₹`, [RegexContextualEntityExtractor.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/RegexContextualEntityExtractor.kt)).
  - Re-verified end-to-end on freshly installed R8 release APK: Onboarding -> Privacy -> Home (`Memories: 1 clusters`, `Recent Captures (6)`), **Search** (`"UPI payment of 500 rupees"`), **Collections** (`Payments & Finance: 1`, `Travel: 2`, `Career & Internships: 1`), **Recall Lens** (`7` blocks, `5` entities), **Recall Remind** (4 extracted trip/internship alerts), **Connected Memories** (`Shimla Trip`), **Recall Clean**, **Ask Recall** (`"What is my PNR number?" -> 4829104756`, `"When is the internship deadline?" -> 22 Dec 2026`, `"How much did I pay for my train ticket?" -> ₹1,485`), **Privacy & Security** (`WindowManager` confirmed `SECURE` / `FLAG_SECURE`), **Help & Licenses** (full offline `open_source_licenses.txt`), and **245 `logcat` lines** with **`0` PII leaks** and **`0` fatal crashes**.
- **System Integration Tests (API 36 `google_apis_ps16k`, 16 KB Kernel `16384` bytes):**
  - **Android Photo Picker & Recall Clean:** Selected `receipt_orig.png`, `receipt_near_dup.jpg` (different SHA-256), and `receipt_distinct_utr.png` (`Rs. 999.00` / `UTR 998877665544`) inside `com.google.android.photopicker`; Recall Clean detected `Near-Duplicates (1)` containing only the 2 matching receipts (`~99%` visual match), excluded the distinct-UTR receipt, displayed `"Remove 1 screenshot(s)?"` with opt-in OS Gallery deletion consent checkbox, and removed cleanly.
  - **PIN / `BiometricPrompt` App Lock & `FLAG_SECURE`:** Verified background -> foreground lock (`BiometricPrompt` `"Unlock Recall"`), PIN `1234` unlock, and active `WindowManager` `SECURE` flag (`FLAG_SECURE`) whenever App Lock or sensitive screens are active.
- **Physical ARM64 Hardware Verification (`OPPO CPH2737`, `arm64-v8a`, Android 16 / SDK 36):**
  - **`LiteRtTextEmbedderTest` (`:core:ai:connectedDebugAndroidTest`):** **`1/1` passed (`0.435s`)** on real ARM64 silicon.
  - **`ScreenshotDaoTest` (`:core:database:connectedDebugAndroidTest`):** **`2/2` passed (`0.183s`, `0.074s`)**.
  - **`HybridSearchBenchmarkTest` (`:core:retrieval:connectedDebugAndroidTest`):** **`1/1` passed (`7.489s`)** across 1,000 synthetic screenshots.
  - **R8 Release Cold Start & Memory (`com.recall.app`):** Installed and launched cleanly (`TotalTime: 1069 ms`, `TOTAL PSS: 84,710 KB` / `~82.7 MB`, `Java Heap: 4,488 KB`, `Native Heap: 4,976 KB`, zero crashes).
- **Remaining Operator Steps (`ENV-001` manual swipe/bundletool, `ENV-002`, `Q-004`):** Supply production upload keystore to sign `.aab`, publish [PRIVACY_POLICY.md](PRIVACY_POLICY.md) to a public HTTPS URL, swipe through physical TalkBack / Gallery deletion manually on-device, and submit Play Console Internal Testing build for Pre-Launch Report.

---

## 3. Phase 13 Verification Results (Observed)

- **Audit Report:** See [AUDIT_REPORT.md](AUDIT_REPORT.md) for full static/dependency/manifest/accessibility findings (`AUD-001` through `AUD-004`).
- **Build & Checks:** `gradlew.bat ktlintFormat :core:model:test testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin compileReleaseKotlin lintDebug ktlintCheck detekt --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `1968` tasks).
- **Unit & Robolectric UI Tests:** **`91` tests executed across 41 suites, `0` failures, `0` errors, `0` skipped:**
  - `AdversarialPipelineEdgeCasesTest`: 3/3 passed (empty OCR, Bengali Unicode script graceful handling, 500-word long-scroll chunking)
  - `RecallAccessibilityAuditTest`: 2/2 passed (sensitive card TalkBack masking, `RecallLensOverlay` custom TalkBack actions)
  - Plus all `86` prior unit, retrieval, ML benchmark, security, database schema, and ViewModel suites passing without regressions.
- **Merged Manifest Permissions & Backup:** Zero `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_IMAGES`, or `USE_EXACT_ALARM`; `android:allowBackup="false"` enforced.
- **Universal Debug APK Size:** `108.01 MB` (`113,255,041` bytes) across all 4 ABIs (`compileReleaseKotlin` verified; `.aab` / single-ABI Play footprint check is Phase 14).
- **Environment Gaps Honestly Recorded:** Hardware TalkBack gesture walk-through, `androidTest` execution (`ScreenshotDaoTest`, `LiteRtTextEmbedderTest`, `HybridSearchBenchmarkTest`), signed release `.aab` testing (`ENV-001`), and external Python `ml-eval/` harness run (`ENV-002`).

---

## 3. Phase 12 Verification Results (Observed)

- **Build & Checks:** `gradlew.bat ktlintFormat :core:model:test testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin lintDebug ktlintCheck detekt --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `1644` tasks).
- **Unit & UI Tests:** **`86` tests executed, `0` failures, `0` errors, `0` skipped:**
  - `ScaleAndEvaluationBenchmarkTest`: 2/2 passed (measured 100 / 1,000 / 5,000 / 10,000 384-d `Int8` scan & hybrid search latency + category/entity/IR quality checks; exact metrics in [PERFORMANCE.md](PERFORMANCE.md))
  - `AppLockManagerTest`: 3/3 passed
  - `AesGcmPayloadCodecTest`: 1/1 passed
  - `LogRedactorTest`: 1/1 passed
  - `SettingsViewModelTest`: 1/1 passed
  - `PerceptualHashMathTest`: 2/2 passed
  - `DuplicateFinderTest`: 4/4 passed
  - `RecallCleanViewModelTest`: 1/1 passed
  - `AskRecallEngineImplTest`: 4/4 passed
  - `MemoryGraphEngineTest`: 3/3 passed
  - `AskRecallViewModelTest`: 1/1 passed
  - `MemoriesViewModelTest`: 1/1 passed
  - `ReminderSuggestionGeneratorTest`: 1/1 passed
  - `ReminderNotificationsAndReceiverTest`: 3/3 passed
  - `RemindersViewModelTest`: 1/1 passed
  - `LensViewModelTest`: 1/1 passed
  - `RegexContextualEntityExtractorTest`: 2/2 passed
  - `LensCoordinateMapperTest`: 2/2 passed
  - `RecallLensOverlayUiTest`: 1/1 passed
  - `RuleHybridCategoryClassifierTest`: 5/5 passed
  - `CollectionRepositoryImplTest`: 2/2 passed
  - `CollectionDetailViewModelTest`: 1/1 passed
  - `CollectionsViewModelTest`: 1/1 passed
  - `QueryParserTest`: 5/5 passed
  - `HybridRankerAndMatcherTest`: 3/3 passed
  - `LexicalScorerTest`: 2/2 passed
  - `SearchRepositoryImplTest`: 2/2 passed
  - `SearchResultsViewModelTest`: 1/1 passed
  - `WordPieceTokenizerTest`: 4/4 passed
  - `TextChunkerTest`: 3/3 passed
  - `InMemoryVectorIndexTest`: 2/2 passed
  - `ScreenshotEmbeddingBuilderTest`: 3/3 passed
  - `OcrTextHelpersTest`: 4/4 passed
  - `MediaHashAndScaleTest`: 2/2 passed
  - `RecallDatabaseSchemaTest`: 1/1 passed
  - `VectorBlobCodecTest`: 2/2 passed
  - `RecallComponentsUiTest`: 4/4 passed
  - `CoreModelsTest`: 3/3 passed
- **Environment Gaps Honestly Recorded:** Python `ml-eval/` harness execution requires external Python setup (`ENV-002`), and physical-device ARM64 Macrobenchmark / ML Kit / LiteRT latency & RAM profiling awaits connected hardware/emulator (`ENV-001`).
- **Universal Debug APK Size:** `108.01 MB` (`113,255,041` bytes) across all 4 ABIs.
