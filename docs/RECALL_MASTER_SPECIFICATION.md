# Recall — Master System Specification

> **Product:** Recall (`Capture anything. Find everything.`)  
> **Organization:** ChiSquareX  
> **Platform:** Android (`minSdk = 26`, `targetSdk = 36`, `compileSdk = 36`)  
> **Core Philosophy:** Offline. Intelligent. Private.

---

## 1. Executive Summary & Vision

Smartphones accumulate thousands of unstructured screenshots—UPI payment receipts, train/flight PNRs, internship deadlines, code snippets, shopping items, recipes, Wi-Fi credentials, and chats—trapped in chronological galleries with no semantic organization.

**Recall** transforms these screenshots into a private, offline, searchable, interconnected, and actionable personal visual memory system. Every core intelligence step—OCR, text embedding, hybrid retrieval, categorization, entity extraction, reminder detection, extractive QA, relationship discovery, and duplicate detection—runs **100% on-device with zero cloud dependencies, zero mandatory accounts, and zero `INTERNET` permission in v1.0**.

---

## 2. Explicit Scope Boundaries: v1.0 Commercial Release vs Post-v1.0

To guarantee a commercial-grade, Play-Store-compliant, <60 MB consumer release without unverified bloat or policy rejections, capabilities are strictly partitioned:

### 2.1 Initial Release Scope (v1.0 — Mandatory)
| Module | v1.0 Capabilities | Governing Spec |
| :--- | :--- | :--- |
| **1. Ingestion** | Photo Picker (multi-select), Share Intent (`SEND`/`SEND_MULTIPLE`), synthetic demo dataset, incremental/resumable indexing, SHA-256 dedup | [ARCHITECTURE.md](ARCHITECTURE.md), [PLAY_STORE.md](PLAY_STORE.md) |
| **2. Offline OCR** | Bundled ML Kit Text Recognition v2 (Latin + Devanagari), block/line/element bounding boxes, normalized + raw text, re-OCR on model bump | [AI_ML_SPEC.md](AI_ML_SPEC.md) |
| **3. Semantic Intelligence** | LiteRT / MediaPipe bundled quantized text embedding, screenshot + block chunking, versioned re-indexing | [AI_ML_SPEC.md](AI_ML_SPEC.md) |
| **4. Hybrid Retrieval** | Room `@Fts4` lexical + in-memory exact cosine scan + exact entity match + metadata/category/date filters + RRF + entity-aware reranking + explainable match chips | [AI_ML_SPEC.md](AI_ML_SPEC.md), [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md) |
| **5. Smart Collections** | 12 categories, multi-label scoring, manual edits, custom collections, favorites, sensitive-category masking | [PRD.md](PRD.md), [AI_ML_SPEC.md](AI_ML_SPEC.md) |
| **6. Recall Lens** | Interactive bounding-box overlay, text selection, structured entity extraction (Phone, Email, URL, Date/Time, Currency/Amount, UPI ID, Txn ID, PNR, Tracking, Org, Deadline), provenance, one-tap copy & user-confirmed actions | [PRD.md](PRD.md), [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) |
| **7. Recall Remind** | Deadline/event extraction, user-confirmed reminders, local notifications (`POST_NOTIFICATIONS` + WorkManager/inexact `AlarmManager`), reboot & timezone recovery | [PRD.md](PRD.md), [PLAY_STORE.md](PLAY_STORE.md) |
| **8. Ask Recall** | Offline extractive QA + deterministic calculations + evidence highlighting + screenshot fallback on low confidence (NO generative LLM) | [AI_ML_SPEC.md](AI_ML_SPEC.md) |
| **9. Connected Memories** | Graph clustering via shared entities, temporal proximity, category affinity, and semantic similarity; accept/edit/reject activity clusters (e.g., trips) | [AI_ML_SPEC.md](AI_ML_SPEC.md) |
| **10A. Visual Clustering & Clean** | Exact SHA-256 duplicates + perceptual `dHash`/`pHash` near-duplicates + optional lightweight visual similarity; clutter insights; user-confirmed deletion | [AI_ML_SPEC.md](AI_ML_SPEC.md), [PLAY_STORE.md](PLAY_STORE.md) |
| **12. Privacy & Security** | Zero `INTERNET` permission, BiometricPrompt lock, Keystore AES-GCM sensitive protection, search exclusion, redacted logging, full index wipe | [SECURITY.md](SECURITY.md) |

### 2.2 Deferred / Feasibility-Gated Capabilities (v1.1+)
1. **Multimodal Text-to-Image Visual Search (Module 10B):** Queries over unlabelled visual attributes with no OCR text (e.g., *"That blue shirt I saved"* when "blue" or "shirt" does not appear in text) require a dual-encoder aligned multimodal model (e.g., MobileCLIP / SigLIP / EmbeddingGemma-2). Because such models exceed the 60 MB base download budget and require device NPU/memory validation, text-to-image search is separated from v1.0 and gated behind Phase 10B feasibility benchmarks and optional Play Asset Delivery.
2. **Broad MediaStore Auto-Discovery (`READ_MEDIA_IMAGES`):** Excluded from v1.0 to ensure clean Google Play Photo & Video Permissions compliance (`ADR-002`). Evaluated in v1.1+ only if core gallery-management justification is approved.
3. **Bengali & Additional Regional Script OCR:** ML Kit Text Recognition v2 does not support Bengali (`ADR-005`). Explicitly documented as unsupported in v1.0; deferred to a pluggable OCR engine module in v1.1+.
4. **On-Device Generative LLM:** Excluded from v1.0 (`ADR-008`); only considered post-v1.0 if NPU/RAM budgets and hallucination guardrails are experimentally validated.

---

## 3. System Architecture Overview

Recall follows a **multi-module Gradle Clean Architecture + MVVM** design:

```text
app (Navigation, Hilt Root, Splash, Biometric Gate, Share/Boot Receivers)
 ├── :core:model         (Pure Kotlin domain models, enums, sealed results)
 ├── :core:common        (Dispatchers, Clock, Redacting Logger, Result helpers)
 ├── :core:database      (Room DB, DAOs, @Fts4, Embedding Blob Store, Migrations)
 ├── :core:datastore     (Preferences DataStore + Keystore AES-GCM helper)
 ├── :core:security      (BiometricLockManager, Redaction, Vault/Exclusion Gate)
 ├── :core:ai            (OcrEngine, TextEmbedder, VectorIndex, EntityExtractor, Classifier, PerceptualHasher)
 ├── :core:retrieval     (QueryParser, HybridRetriever, RRF, Reranker, ExtractiveQA, MemoryGraph)
 ├── :core:media         (PhotoPicker, ShareImporter, UriResolver, Thumbnailer, DemoSeeder)
 ├── :core:notifications (ReminderScheduler, NotificationHelper, Boot/Timezone Rescheduler)
 ├── :core:ui            (Material 3 Design System, Theme, Reusable Components, Lens Overlay)
 └── :feature:*          (home, onboarding, ingestion, search, lens, collections, reminders, ask, memories, clean, settings)
```

Full module contracts, interfaces, and pipelines are specified in [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md).

---

## 4. Non-Functional Commitments (Summary)

- **Offline Guarantee:** 100% of core features work in airplane mode on first run (bundled ML Kit + bundled text embedding model + bundled demo dataset).
- **Scale Target:** Designed and benchmarked for **100, 1,000, 5,000, and 10,000 screenshots**.
- **Preliminary Latency Targets:** P95 hybrid search `< 300 ms` after warm index load on reference mid-range ARM64 device (see [docs/PERFORMANCE.md](docs/PERFORMANCE.md) for all targets and disclaimer that targets are pre-benchmark engineering goals).
- **Size Target:** Core AAB user download `< 60 MB` (via ABI splits and quantized models).
- **Reliability:** Idempotent, resumable WorkManager ingestion pipeline resilient to process death, reboot, revoked URI permissions, deleted gallery images, and corrupted bitmaps.
- **Accessibility:** TalkBack labels, >=48 dp touch targets, WCAG AA contrast in dark/light themes, dynamic font scaling, reduced-motion respect, non-color state cues.

---

## 5. Cross-Document Consistency Rules

1. Any change to a database column or index must update [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md).
2. Any new Android permission or third-party SDK must update [docs/PLAY_STORE.md](docs/PLAY_STORE.md) and [docs/SECURITY.md](docs/SECURITY.md).
3. Any change to retrieval scoring or model selection must update [docs/AI_ML_SPEC.md](docs/AI_ML_SPEC.md) and [docs/DECISIONS.md](docs/DECISIONS.md).
