# Project Progress Log — Recall

> **Current Phase:** Phase 10 Complete — Ready for Phase 11  
> **Last Updated:** 2026-12-11  
> **Workspace:** `c:\Users\rikde\Desktop\recall v2`  
> **GitHub Remote:** `https://github.com/Debarghya1508/Recall-Version-2`

---

## 1. Phase Status Overview

| Phase | Title | Status | Gate Notes |
| :--- | :--- | :--- | :--- |
| **Phase 0** | Product Specification & Engineering Planning | **Completed** | All 16 spec docs authored; toolchain installed; GitHub connected |
| **Phase 1** | Project Initialization & Architecture | **Completed** | 22-module Gradle project, Room v1, Hilt, CI |
| **Phase 2** | Premium UI/UX & Design System | **Completed** | Material 3 Dark/Light tokens, adaptive nav shell, all 17 screens, Compose UI & VM tests |
| **Phase 3** | Screenshot Ingestion & Offline OCR | **Completed** | Photo Picker, Share Intent, Demo Seeder, SHA-256 dedup, WorkManager + ML Kit Latin/Devanagari OCR |
| **Phase 4** | Semantic Embeddings & Vector Indexing | **Completed** | Bundled `all-MiniLM-L6-v2-int8.tflite` + `vocab.txt`, LiteRT `1.4.2`, WordPiece + `TextChunker`, Int8 Room blobs + `InMemoryVectorIndex`, `ReindexEmbeddingsWorker` |
| **Phase 5** | Hybrid Retrieval & Intelligent Search | **Completed** | `QueryParser`, field-weighted BM25 `LexicalScorer`, `ConstraintMatcher`, `HybridRanker` RRF + guardrails, `SearchRepositoryImpl`, `SearchResultsViewModel` + UI |
| **Phase 6** | Smart Collections & Categorization | **Completed** | `RuleHybridCategoryClassifier` (12 categories, Macro-F1 tested), `CollectionRepositoryImpl`, `ScreenshotCategoryHelper`, `ClassifyBackfillWorker`, Favorites, Custom Collections, locked overrides & sensitive preview masking |
| **Phase 7** | Recall Lens, Entity Extraction & Smart Actions | **Completed** | `RegexContextualEntityExtractor` (11 entity types, confidence tiers & provenance), `EntityBackfillWorker`, exact `ContentScale.Fit` `RecallLensOverlay` zoom/tap geometry, user-confirmed smart actions |
| **Phase 8** | Intelligent Reminders (Recall Remind) | **Completed** | `ReminderSuggestionGenerator`, dual inexact `AlarmManager` + `WorkManager` `ReminderSchedulerImpl` (no `USE_EXACT_ALARM`), DB-status dedup, sensitive notification redaction, `BootAndTimezoneReceiver`, Screen 11 & Lens quick-remind |
| **Phase 9** | Ask Recall & Connected Memories | **Completed** | Deterministic `AskRecallEngineImpl` + `AskRecallAmountHelper` (deduped sums, conflict safety gates, `blockId` citations into Recall Lens) and `MemoryGraphEngine` / `MemoryGraphRepositoryImpl` (weighted graph, anti-merge guardrails, persistent `rejected_memory_pairs`) |
| **Phase 10** | Visual Search & Duplicate Detection | **Completed** | `AndroidPerceptualHasher` (`dHash` + zero-mean `pHash`), `DuplicateDao` + `DuplicateFinder` (receipt-template guardrails for distinct `TXN_ID`/`AMOUNT`/`DATE`, clutter detection), Screen 14 `RecallCleanScreen` with `MediaStore.createDeleteRequest` consent, [Phase 10B Memo](PHASE10B_VISUAL_SEARCH_MEMO.md) |
| **Phase 11** | Privacy, Security & Biometric Protection | **Ready to Start** | Keystore AES-GCM hardening, Biometric lock gate, `FLAG_SECURE`, PII log redaction & full wipe audit |
| **Phase 12–14** | Evaluation, Audit & Release Engineering | **Pending** | Follow [ROADMAP.md](ROADMAP.md) sequentially |

---

## 2. Phase 10 Verification Results (Observed)

- **Build & Checks:** `gradlew.bat ktlintFormat :core:model:test testDebugUnitTest assembleDebug compileDebugAndroidTestKotlin lintDebug ktlintCheck detekt --no-daemon` -> **`BUILD SUCCESSFUL`** (exit `0`, `1628` tasks).
- **Unit & UI Tests:** **`79` tests executed, `0` failures, `0` errors, `0` skipped:**
  - `PerceptualHashMathTest`: 2/2 passed (gradient `dHash` invariance & zero-mean 2D-DCT `pHash` brightness invariance + wave pattern separation)
  - `DuplicateFinderTest`: 4/4 passed (SHA-256 & perceptual grouping with "Keep Best", receipt-template guardrail sparing distinct UPI `TXN_ID`/`AMOUNT` templates, expired OTP/deadline clutter detection, dismissed group suppression)
  - `RecallCleanViewModelTest`: 1/1 passed (`selectNonBestInGroup` without auto-delete, explicit confirmation calling `markDeleteCandidates`)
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
  - `LogRedactorTest`: 1/1 passed
  - `SearchViewModelTest`: 1/1 passed
- **Instrumentation Test Compilation:** `ScreenshotDaoTest` (`:core:database`), `LiteRtTextEmbedderTest` (`:core:ai`), and `HybridSearchBenchmarkTest` (`:core:retrieval`) compiled cleanly via `compileDebugAndroidTestKotlin`; live on-device execution and real Gallery `MediaStore.createDeleteRequest` dialog flow remain pending hardware/emulator (`ENV-001`).
- **Privacy & Policy Manifest Audit:** Confirmed `INTERNET`, `ACCESS_NETWORK_STATE`, `READ_MEDIA_IMAGES`, `USE_EXACT_ALARM`, and `SCHEDULE_EXACT_ALARM` remain **absent** from merged debug `AndroidManifest.xml`.
- **Universal Debug APK Size:** `108.01 MB` (`113,255,041` bytes) across all 4 ABIs.
