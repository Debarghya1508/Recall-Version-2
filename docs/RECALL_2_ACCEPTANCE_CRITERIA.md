# RECALL 2.0 — Phase-Gated Acceptance Criteria & Quality Benchmarks

> **Rule:** Code compiling is never completion. Every phase below must pass its functional, automated, security, and measurement gates before progression. Honest status (`Implemented` vs `Unit-tested` vs `Instrumentation-tested` vs `Physically qualified` vs `Blocked`) is mandatory.

---

## 1. Foundational Phase Exit Gates (Phases 15–19)

### Phase 15 — Baseline Audit
- Complete inspection of `v1.4.1` (`6218834`), reproducible unit/lint/bundle baseline recorded (`112/112` tests across `47` suites, `82.53 MB` `.aab`), PSS growth root causes documented, and all 5 `RECALL_2_*` docs created on branch `feat/recall-2.0`.

### Phase 16 — Persistent Memory Core
- Backward-compatible `MemoryItem` / `MemoryArtifact` unified domain abstraction supporting images, PDFs, notes, URLs, and structured records without destructive migrations.
- Persistent generation-versioned vector index supporting incremental insert/delete/tombstone compaction, atomic generation activation, corruption checksum detection, automatic fallback/rebuild, and separate model namespaces.
- Durable 9-stage ingestion pipeline tracking per-stage persistence + idempotent `operationId`, pause/resume controls, deferred post-startup coordinator, and serialized `LiteRtTextEmbedder` mutex.
- **Automated Gate:** Crash/interruption recovery tests + multi-generation vector integrity tests + 10k-scale index persistence benchmark passing on JVM & Android instrumentation (`recall_api36_ps16k` or physical ARM64).

### Phase 17 — Multimodal Vision
- Offline `ml-eval/` benchmark comparing candidate commercially licensed CLIP-family encoders vs `v1.4` label/color heuristic before integration.
- Separate visual semantic index namespace; textless natural-language image retrieval (*"mountains and lake"*, *"blue shirt"*) + PDF page/layout block extraction with provenance.
- **Automated Gate:** Multimodal `Recall@10` improvement over `v1.4` baseline + zero unlicensed weights + measured Android inference latency & thermal check.

### Phase 18 — Multilingual Intelligence
- Offline script detection & OCR routing verified for Latin, Devanagari, and Bengali candidate evaluation.
- Multilingual retrieval benchmark across English, Hindi, Bengali, and Romanized/transliterated queries + Indian currency/lakh/crore/PNR/UPI/date normalizer tests (preserving raw values intact).

### Phase 19 — Local RAG (`Ask Recall 2.0`)
- Modular RAG orchestrator with bounded iteration/time budgets, prompt-injection sanitization, clickable claim-level block/page citations, conflicting-evidence detection, and 3-tier `LocalGenerationProvider` (`Essential`/`Enhanced`/`Advanced`).
- **Quality Gates:** `100%` critical numeric/ID accuracy, `0` unsupported claims in critical QA suite, `>= 98%` citation precision on held-out eval split.

---

## 2. System, Security & Product Gates (Phases 20–32)

- **Phases 20–24 (Knowledge Graph 3.0, Sentinel, Finance, Universal Capture, Time Machine):**
  - Incremental graph neighborhood updates without full-graph $O(N^2)$ recompute; zero false entity merges on distinct financial/ID fixtures; fixed-precision money arithmetic (`BigDecimal`/minor units); CSV formula-injection neutralization; corrupt PDF resilience; explicit user toggle/reset for local personalization.
- **Phase 25 (Security 2.0):**
  - Zero `INTERNET`/`ACCESS_NETWORK_STATE`; plaintext thumbnails deleted/encrypted for vaulted items; `FLAG_SECURE` active on vaulted/sensitive Lens views; sensitive inference & chat cleared immediately on App Lock; encrypted SAF backup & validated rollback tested under fuzz/corruption inputs.
- **Phase 26–28 (Adaptive Runtime, UX 2.0 & Scale Qualification):**
  - Measured targets on defined mid-range ARM64 / Android reference device: Cold-start median `< 800 ms` (`P95 < 1.2s`), cold-start idle `PSS < 120 MB`, active core ingestion `PSS < 450 MB`, warm 10k search `P95 < 300 ms`, warm 50k search `P95 < 500 ms`, `100,000`-item library verified without OOM, core `arm64-v8a` Play download `< 60 MB`.
- **Phase 29–32 (ML Lab, QA, Observability & Supply Chain):**
  - Zero-leakage `ml-eval/` ablation suite (`Recall@10 >= 0.95`, `nDCG@10 >= 0.85`, `ANN Recall@10 >= 0.95`, Entity `Macro-F1 >= 0.90`, Duplicate precision `>= 0.99`), multi-API matrix + process-death tests, PII-free Diagnostics Center, dependency verification, SBOM/license matrix, 16 KB ELF CI check, and trademark/Play compliance packet.
