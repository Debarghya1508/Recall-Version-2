# RECALL 2.0 — System Architecture & Evolution Blueprint (Phase 15)

> **Purpose:** Define target clean interfaces and boundary evolution from Recall `v1.4.1` (`22` modules) to **Recall 2.0** without big-bang rewrites or destructive data loss.

---

## 1. Preserved Foundation (`v1.4.1` -> `v2.0`)

Recall retains its verified 22-module Gradle Clean Architecture + MVVM layout (`:app`, 10 `:core:*`, 11 `:feature:*`), introducing evolutionary interfaces rather than unnecessary Gradle module proliferation:

```mermaid
flowchart TB
  App["app (Navigation, Biometrics, Widget, WorkManager Init, Startup Deferral)"]
  UI["core:ui (Material 3, LensOverlay, Canvas Visuals, Accessibility)"]
  Features["feature:* (Home, Search, Ask, Lens, Memories, Clean, Collections, Reminders, Workspaces, Timeline, Settings)"]
  CoreModel["core:model (Unified MemoryItem, Graph 3.0, RAG, Ledger, Diagnostics Contracts)"]
  CoreAI["core:ai (LiteRT Mutex + Vision CLIP/Doc + Multilingual OCR + Entities)"]
  CoreRetrieval["core:retrieval (Persistent Index Engine, Bounded RAG State Machine, KG 3.0, Finance, Sentinel)"]
  CoreDB["core:database (Room v2+, FTS4, Durable Pipeline State, Vault Isolation)"]
  CoreMedia["core:media (Ingestion State Machine, PDF/URL/Share Import, Keystore Vault 2.0)"]
  CoreSec["core:security (Keystore, Biometrics, SAF Encrypted Backup, Privacy Gate)"]
  CoreRuntime["core:common + datastore (Adaptive AI Runtime Scheduler, Model Registry, Preferences)"]

  App --> Features
  App --> UI
  Features --> UI
  Features --> CoreModel
  Features --> CoreRetrieval
  CoreRetrieval --> CoreAI
  CoreRetrieval --> CoreDB
  CoreRetrieval --> CoreModel
  CoreMedia --> CoreAI
  CoreMedia --> CoreDB
  CoreMedia --> CoreSec
  CoreAI --> CoreRuntime
  CoreDB --> CoreModel
```

---

## 2. Core Architectural Upgrades Mapped by Phase

### 2.1 Phase 16 — Persistent Memory Core (`:core:model`, `:core:database`, `:core:retrieval`, `:core:media`)
1. **Unified Memory Model (`MemoryItem`):** Backward-compatible domain projection & additive Room extension over existing `screenshots` table supporting `SCREENSHOT`, `PHOTO`, `PDF`, `SCANNED_DOCUMENT`, `TEXT_NOTE`, `URL_BOOKMARK`, and `STRUCTURED_RECORD` without breaking any existing `v1.x` DAO contracts or user rows.
2. **Pluggable Persistent Vector Index (`VectorIndexEngine`):**
   - Replaces volatile RAM-only `LinkedHashMap` rebuild with binary persistent storage stored under `filesDir/indexes/<modelSpaceKey>/` containing versioned generation directories (`gen_<N>/vectors.bin` + `manifest.json` + checksum + tombstones + atomic `CURRENT` pointer).
   - Evaluates quantized exact memory-mapped/buffered scan vs pure-Kotlin HNSW at `1k`, `10k`, and `50k` chunks (`>= 95%` ANN recall vs exact oracle) and enforces isolated namespaces per `(modelId, modelVersion, dimension, normalization)`.
   - Keeps lock-free atomic snapshot reads during concurrent background writes and deterministic rebuild/rollback if corruption or checksum mismatch occurs.
3. **9-Stage Durable Ingestion State Machine:**
   - Explicit tracked stages: `DISCOVERED -> AUTHORIZED -> DECODED -> OCR_DONE -> ENTITIES_DONE -> EMBEDDED -> CLASSIFIED -> PUBLISHED -> GRAPH_UPDATED`.
   - Each job carries unique `operationId`, `retryCount`, `attemptClaimedAtMs`, transactional artifact publication, stale-claim recovery (`> 10 min` dead worker), and post-startup deferred scheduling (`DeferredStartupCoordinator`) so cold launch avoids starting heavy ML pipelines immediately.
4. **Interpreter Concurrency Fix:** Mutex protection & direct-buffer reuse in `LiteRtTextEmbedder` (`AUD-201` remediation).

### 2.2 Phase 17–18 — Multimodal & Multilingual AI (`:core:ai`)
- **Capability-Gated Multimodal Encoder Interface (`MultimodalEmbedder`):** Strictly separated embedding space (`vision_clip_v1` etc.) from text-only `minilm_l6_v2`, evaluated offline in `ml-eval/` for commercial license, INT8 quantization, preprocessing parity, and NPU/CPU latency before integration.
- **Document & Layout Extraction:** Page-aware blocks, reading order, overlapped Unicode-safe chunking for long documents & multi-page PDFs.
- **Multilingual OCR & Contextual Normalization:** Script detection router (`LATIN`, `DEVANAGARI`, `BENGALI` candidate), multilingual embedding benchmark (`EN/HI/BN` + Romanized), plus Indian number (`lakh`/`crore`), currency (`₹`/INR), PNR/UPI, and disambiguated date canonicalizers.

### 2.3 Phase 19–22 — Local RAG, Knowledge Graph 3.0, Sentinel & Finance (`:core:retrieval`)
- **Bounded RAG Pipeline (`AskRecallOrchestrator`):** Decomposed explicit stages (`Intent -> Coreference -> Subqueries -> Retrieve -> Sufficiency Check -> Synthesize -> Claim-Level Citation Verify -> Abstain`) with hard step/time/token caps, prompt-injection firewall treating memory text strictly as untrusted data, and 3-tier `LocalGenerationProvider` (`Essential` extractive fallback, `Enhanced` structured synthesis + reranker, `Advanced` optional verified local LLM).
- **Temporal Knowledge Graph 3.0 (`KnowledgeGraphStore`):** Typed nodes (`12` types) and typed edges (`10` types) stored cleanly in Room with incremental neighborhood maintenance, conservative entity resolution (never merging distinct individuals/transactions on weak signals), persistent rejections, and viewport-culled Constellation rendering.
- **Financial & Proactive Engines:** Fixed-precision decimal currency math (`Long` minor units / `BigDecimal`), explicit confirmation flows for Sentinel reminders/Daily Briefing, and CSV export with `=`, `+`, `-`, `@` formula-injection escaping.

### 2.4 Phase 25–26 — Privacy 2.0 & Adaptive Mobile AI Runtime
- **Vault Partitioning & Thumbnail Isolation:** Encrypted vault blobs (`AES/GCM/NoPadding`), removal/encryption of plaintext thumbnails for vaulted items, dynamic `FLAG_SECURE` in `LensDetail` when inspecting sensitive/vaulted records, lock-time immediate cancellation of active sensitive inference/conversations, and SAF versioned encrypted backup (PBKDF2/Argon2id + AES-GCM).
- **Adaptive Runtime Scheduler & Model Registry:** Coordinates decode + OCR + embeddings + LLM queues against `ActivityManager.MemoryInfo`, `PowerManager.getCurrentThermalStatus()`, battery charging state, and user profile (`Eco` / `Balanced` / `Performance`), backed by an auditable Model Registry recording SHA-256 hashes, dimensions, licenses, and quantization specs.
