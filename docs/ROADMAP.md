# Development Roadmap (Phases 0–14) — Recall

> **Governance:** [AGENTS.md](../AGENTS.md) | **Master Spec:** [RECALL_MASTER_SPECIFICATION.md](RECALL_MASTER_SPECIFICATION.md)

Each phase defines objectives, scope, dependencies, deliverables, risks, automated/manual verification, acceptance criteria, and Definition of Done (DoD). Initial commercial release (**v1.0**) completes Phases 0–14 excluding feasibility-gated **Phase 10B (Multimodal Text-to-Image)** unless independently validated.

---

## Phase 0: Product Specification & Engineering Planning *(Current Phase)*
- **Objectives:** Inspect environment, verify stack/licenses/policies, resolve contradictions, and author complete persistent specification suite.
- **Scope:** Environment audit, Play policy/SDK research, ADRs, schema/architecture/UI/AI/ML/security/testing/roadmap docs.
- **Dependencies:** None.
- **Deliverables:** `AGENTS.md`, `README.md`, and all 14 `docs/*.md` files.
- **Risks:** Missing local toolchain (Git/JDK/Android SDK) blocks Phase 1 until installed.
- **Verification:** Cross-document consistency audit across all 16 files; zero unverified claims.
- **Acceptance Criteria & DoD:** All 16 docs complete, consistent, contradictions resolved in `DECISIONS.md`, completion report delivered.

## Phase 1: Project Initialization & Architecture
- **Objectives:** Initialize Git/GitHub (`Recall Version 2`), Gradle Kotlin DSL multi-module workspace, Version Catalog, Hilt, Room skeleton, CI pipeline.
- **Scope:** `:app` + `:core:*` + `:feature:*` module stubs, `libs.versions.toml`, Detekt/ktlint, GitHub Actions CI, zero `INTERNET` permission manifest.
- **Dependencies:** Phase 0 + JDK 17/21, Android Studio/SDK 36, Git/GitHub.
- **Deliverables:** Compiling debug APK/AAB, passing `:core:common`/`:core:model` unit tests, green CI workflow.
- **Risks:** Version conflicts across Kotlin 2.2 / Compose BOM / Hilt / Room KSP.
- **Tests:** JUnit unit tests for `AppResult`, `LogRedactor`, `RecallDatabase` schema export; manual debug launch on emulator.
- **Acceptance Criteria & DoD:** `./gradlew assembleDebug testDebugUnitTest lintDebug` passes cleanly with 0 errors.

## Phase 2: Premium UI/UX & Design System
- **Objectives:** Implement `:core:ui` Material 3 theme (Dark/Light), typography, shared components, edge-to-edge navigation shell, and primary screen skeletons.
- **Scope:** Screens 1–4, 16, 17 implemented; remaining screens wired as navigable typed routes with authentic empty/loading states (no fake hardcoded search data).
- **Dependencies:** Phase 1.
- **Deliverables:** `RecallTheme`, `NavHost`, adaptive `NavigationBar`/`NavigationRail`, Compose UI tests & TalkBack audit.
- **Risks:** WindowInsets overlap or contrast regressions in Light/Dark modes.
- **Tests:** Compose UI tests for navigation, theme switching, and accessibility semantics (`>=48.dp` targets).
- **Acceptance Criteria & DoD:** All top-level routes navigate smoothly, WCAG AA contrast verified, TalkBack focus order validated.

## Phase 3: Screenshot Ingestion & Offline OCR
- **Objectives:** Build Photo Picker, Share Intent, Demo Dataset Seeder, WorkManager resumable ingestion pipeline, and bundled ML Kit Latin + Devanagari OCR.
- **Scope:** `:core:media`, `:core:ai` (`OcrEngine`), Room `screenshots` / `ocr_documents` / `ocr_blocks` / `screenshot_fts`, Screen 5 (Indexing).
- **Dependencies:** Phase 1, Phase 2.
- **Deliverables:** End-to-end offline ingestion + OCR + Room persistence + cancellation/retry.
- **Risks:** Transient Share Intent URI permission loss; OOM on huge screenshots; 16 KB `.so` alignment in ML Kit.
- **Tests:** Unit tests for SHA-256 dedup, text normalization, state transitions; Instrumented tests for WorkManager crash recovery and ML Kit OCR on sample Latin/Devanagari images.
- **Acceptance Criteria & DoD:** 50 screenshots ingest & OCR offline in airplane mode; killing app mid-job resumes cleanly without duplicates.

## Phase 4: Semantic Embeddings & Vector Indexing
- **Objectives:** Integrate LiteRT/MediaPipe embedding runtime, benchmark Candidate A (`USE` 6.1 MB) vs Candidate B (`all-MiniLM-L6-v2` INT8 ~23 MB), implement chunking + Int8 vector blob storage + in-memory index.
- **Scope:** `:core:ai` (`TextEmbedder`), `VectorBlobCodec`, `InMemoryVectorIndex`, model versioning & background re-indexing.
- **Dependencies:** Phase 3.
- **Deliverables:** Selected embedding model bundled in `assets/`, benchmark report comparing A vs B, passing vector similarity tests.
- **Risks:** Model size pushing AAB > 60 MB; slow cold-start model load; truncation on dense screenshots.
- **Tests:** Unit tests for chunker, L2-normalization, Int8 quantization error bounds (<1% cosine drift); Android benchmark test for init time & latency.
- **Acceptance Criteria & DoD:** Bundled model loads offline, embeds chunks < 60 ms/item on reference device, AAB size stays < 60 MB.

## Phase 5: Hybrid Retrieval & Intelligent Search
- **Objectives:** Implement `QueryParser`, FTS4 lexical scorer, exact entity filter, temporal parser (content vs capture date), RRF fusion, reranker, and Screens 6–7.
- **Scope:** `:core:retrieval` (`HybridSearchEngine`), `:feature:search`, explainability chips, relevance thresholding.
- **Dependencies:** Phase 4, Phase 7 entity schema (or shared entity tokens).
- **Deliverables:** Natural language search supporting conceptual, exact ID, numerical, and temporal queries.
- **Risks:** Semantic noise drowning exact PNR/amount queries; slow DB joins on 10k rows.
- **Tests:** Unit tests for temporal/currency parsing, RRF math, exact-ID boost; Instrumented tests with 1k–10k synthetic rows measuring P50/P95 latency.
- **Acceptance Criteria & DoD:** Exact PNR/UPI/amount queries rank #1 when present; P95 search < 300 ms on reference dataset; meaningful empty state on irrelevant queries.

## Phase 6: Smart Collections & Categorization
- **Objectives:** Implement 12-category multi-label classifier, custom collections, favorites, manual overrides, sensitive masking, and Screens 9–10.
- **Scope:** `:core:ai` (`CategoryClassifier`), `:feature:collections`, sensitive category preview blur.
- **Dependencies:** Phase 3, Phase 4.
- **Deliverables:** Auto-categorization pipeline, custom collection CRUD, sensitive thumbnail masking.
- **Risks:** False-positive `Sensitive` hiding legitimate receipts; low Macro-F1 on ambiguous screenshots.
- **Tests:** Labeled validation split Macro-F1 unit test; UI tests for manual re-categorization and sensitive masking.
- **Acceptance Criteria & DoD:** Multi-label classification updates live on ingestion; manual corrections persist across re-indexing.

## Phase 7: Recall Lens, Entity Extraction & Smart Actions
- **Objectives:** Implement deterministic + contextual entity extraction (11 entity types) with bounding-box provenance and interactive Recall Lens Screen 8.
- **Scope:** `:core:ai` (`EntityExtractor`), `:core:ui` (`RecallLensOverlay`), `:feature:lens`.
- **Dependencies:** Phase 3.
- **Deliverables:** Zoomable Lens viewer, selectable text blocks, confidence-tiered entity action sheet.
- **Risks:** Bounding-box coordinate drift under EXIF rotation + Compose `ContentScale.Fit` + zoom transforms; false-positive UPI/PNR matches.
- **Tests:** Unit tests for all 11 entity extractors + Indian formats (UPI, ₹, INR, IRCTC PNR, DD/MM/YYYY); Compose UI test verifying box alignment & action confirmation.
- **Acceptance Criteria & DoD:** Precision/Recall verified on labeled test set; low-confidence entities marked clearly; zero unconfirmed external actions.

## Phase 8: Intelligent Reminders (Recall Remind)
- **Objectives:** Implement deadline extraction, user-confirmed reminder creation, WorkManager/AlarmManager notifications, boot/timezone receivers, and Screen 11.
- **Scope:** `:core:notifications`, `:feature:reminders`, `BootAndTimezoneReceiver`.
- **Dependencies:** Phase 7.
- **Deliverables:** Suggestion cards, confirmation/edit dialog, reliable local notifications without `USE_EXACT_ALARM`.
- **Risks:** OEM battery optimizations delaying notifications; missed reschedule after reboot or timezone change.
- **Tests:** Unit tests for deadline parser; Instrumented/Robolectric tests for `BootAndTimezoneReceiver` & notification channel creation; manual reboot test.
- **Acceptance Criteria & DoD:** Zero auto-scheduled reminders without user tap; notifications fire accurately on test device and survive reboot.

## Phase 9: Ask Recall & Connected Memories
- **Objectives:** Build offline extractive QA engine (`AskRecallEngine`), activity clustering (`MemoryGraphEngine`), and Screens 12–13.
- **Scope:** `:core:retrieval`, `:feature:ask`, `:feature:memories`.
- **Dependencies:** Phase 5, Phase 6, Phase 7.
- **Deliverables:** Grounded QA with evidence highlighting; trip/activity memory clusters with accept/edit/reject.
- **Risks:** Fabricating totals across unrelated screenshots; over-merging unrelated events.
- **Tests:** Unit tests for QA intent routing, currency summation, fallback-to-screenshots behavior, and cluster rejection persistence.
- **Acceptance Criteria & DoD:** Answers always cite source screenshot & bounding box; low-confidence queries never fabricate values; rejected clusters stay suppressed.

## Phase 10: Visual Search & Duplicate Detection
- **Objectives:**
  - **Phase 10A (v1.0 Mandatory):** Exact SHA-256 + `dHash`/`pHash` near-duplicate detection, clutter analysis, visual clustering, and Recall Clean (Screen 14).
  - **Phase 10B (v1.1+ Feasibility-Gated):** Evaluate multimodal text-to-image model (e.g., MobileCLIP/SigLIP) for unlabelled visual search via optional Play Asset Delivery.
- **Scope:** `:core:ai` (`PerceptualHasher`), `:core:retrieval` (`DuplicateFinder`), `:feature:clean`.
- **Dependencies:** Phase 3.
- **Deliverables:** Side-by-side duplicate review, safe `MediaStore.createDeleteRequest` flow, Phase 10B feasibility memo.
- **Risks:** Near-duplicate threshold either missing cropped duplicates or grouping distinct UPI receipts with identical templates.
- **Tests:** Synthetic crop/compression/template-receipt test suite; UI test verifying explicit confirmation before delete.
- **Acceptance Criteria & DoD:** Zero automatic deletions; distinct UPI receipts with different amounts/IDs are NOT falsely flagged as duplicates.

## Phase 11: Privacy, Security & Biometric Protection
- **Objectives:** Harden BiometricPrompt lock, Android Keystore AES-GCM sensitive protection, sensitive search exclusion, PII log redaction, and Screen 15.
- **Scope:** `:core:security`, `:core:datastore`, `:feature:settings`.
- **Dependencies:** Phase 2, Phase 5, Phase 6.
- **Deliverables:** Biometric lock gate, verified log redaction, manifest audit (`INTERNET` absent), full index wipe.
- **Risks:** Biometric bypass via multi-window/recents snapshot (`FLAG_SECURE` needed when locked/sensitive!).
- **Tests:** Unit tests for Keystore wrapper & `LogRedactor`; Instrumented/manual tests for background lock timeout, `FLAG_SECURE` screenshot prevention on lock screen, and full index wipe.
- **Acceptance Criteria & DoD:** Zero PII in logcat release builds; `INTERNET` permission absent; sensitive items unreachable from default search/Ask Recall.

## Phase 12: AI/ML Evaluation & Performance Optimization
- **Objectives:** Run research-grade offline evaluation in Python + on-device Android Macrobenchmark across 100, 1k, 5k, and 10k synthetic datasets; tune RRF weights and optimize latency/RAM/battery.
- **Scope:** `ml-eval/` Python harness (train/val/test splits, zero leakage), `benchmark/` Macrobenchmark & Baseline Profiles.
- **Dependencies:** Phases 4–11.
- **Deliverables:** Reproducible evaluation report (Recall@K, MRR@10, nDCG@10, CER/WER, Entity F1, Macro F1, Duplicate accuracy) + on-device P50/P95 latency & memory profile.
- **Risks:** Latency > 300 ms at 10k items or OOM during bulk indexing.
- **Tests:** Automated Macrobenchmark suite + Python evaluation suite.
- **Acceptance Criteria & DoD:** Baseline Profile generated; all Phase 12 metrics recorded honestly from actual runs; targets met or variances documented in `PERFORMANCE.md`.

## Phase 13: Comprehensive Testing & Independent Code Audit
- **Objectives:** Reach full automated test coverage targets, run static analysis (Detekt, Android Lint, Dependency Guard), perform adversarial edge-case & accessibility audit.
- **Scope:** Whole repo QA, monkey/process-death stress tests, TalkBack pass on all 17 screens.
- **Dependencies:** Phase 12.
- **Deliverables:** Audit report, 0 high/critical defects, verified offline airplane-mode end-to-end checklist.
- **Acceptance Criteria & DoD:** 100% test suite green, 0 lint errors, independent checklist signed off.

## Phase 14: Release Engineering & Play Store Preparation
- **Objectives:** Configure release signing (Play App Signing), R8 shrinking/obfuscation, AAB generation, 16 KB `.so` verification, license attribution generation, Data Safety & Privacy Policy docs, internal testing track release.
- **Scope:** Release build config, `About/Licenses` plugin (`AboutLibraries`), Play Console metadata & assets.
- **Dependencies:** Phase 13.
- **Deliverables:** Signed release `.aab`, verified `readelf` 16 KB report, completed `PLAY_STORE.md` submission packet.
- **Acceptance Criteria & DoD:** Release AAB passes Play Console Pre-Launch Report on physical/emulated devices with 0 crashes and <60 MB download size.
