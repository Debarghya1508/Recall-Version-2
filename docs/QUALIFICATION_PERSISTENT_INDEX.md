# Recall 2.0 Qualification Report — Persistent Memory & Vector Index Infrastructure (Phase 16)

> **Scope:** Phase 16 deliverables (`ADR-031`): Unified `MemoryItem` domain contract, Room `v2 -> v3` additive migration, checksummed generation-versioned binary vector engine (`PersistentQuantizedVectorEngine`), `HnswVectorEvaluator`, mutex-serialized `LiteRtTextEmbedder`, and durable 9-stage ingestion pipeline.  
> **Qualification Date:** 2026-12-15  
> **Reference Device:** Physical `OPPO CPH2737` (Android 16, `arm64-v8a`) + Host JVM (Windows 11, Temurin JDK 21)

---

## 1. Qualification Status Matrix

| Component / Capability | Highest Verified Status | Evidence Summary |
| :--- | :--- | :--- |
| **Room Schema `v2 -> v3` (`MIGRATION_2_3`) & Stale Claim Recovery** | **Physically Qualified** | `ScreenshotDaoTest` (`6/6` passed on `CPH2737`, covering `v1->v2->v3`, standalone `v2->v3`, expired `PROCESSING` claim recovery, 3,000-row `CursorWindow`) |
| **Thread-Safe `LiteRtTextEmbedder` Mutex + Reusable Buffers (`AUD-201`)** | **Physically Qualified** | `LiteRtTextEmbedderTest` (`2/2` passed on `CPH2737`, incl. 8-way concurrent embedding vs sequential baseline) |
| **Hybrid Search Engine (`PersistentQuantizedVectorEngine`-backed)** | **Physically Qualified** | `HybridSearchBenchmarkTest` (`1/1` passed on `CPH2737`, 1,000 indexed screenshots) |
| **Vector Index Persistence, Compaction, CRC32 Rollback & Space Isolation** | **Unit-Tested** | `VectorIndexEngineTest` (`3/3` passed on JVM: restart reload, delta/tombstone compaction, CRC32 corruption rollback, concurrent read/write, HNSW comparison) |
| **9-Stage Pipeline Transitions, Coalesced Graph Debounce & Vector Bridge** | **Unit-Tested** | `PostOcrPipelineCoordinatorTest` + `UnifiedMemoryModelsTest` (`0` failures; 5 rapid items trigger `1` coalesced graph recompute) |
| **Thermal Throttling (`THERMAL_STATUS_SEVERE`), Pause/Resume & Startup Deferral** | **Compiled / Code-Reviewed** | Integrated cleanly into `IngestionStageTracker`, `IndexScreenshotWorker`, `MediaIngestionCoordinatorImpl`, `RecallApplication`; UI toggle & live thermal soak test pending Phase 26/28 |
| **50k–100k Scale Partitioning / Physical R8 Cold-Start PSS Delta** | **Not Yet Physically Measured** | Tracked under `RSK-201` / Phase 28 benchmark suite |

---

## 2. Measured Vector Engine Comparison (1,000 Vectors × 384-d `Int8`)

| Engine | Build Time | Search Recall@10 vs Exact Oracle | Notes |
| :--- | :--- | :--- | :--- |
| `PersistentQuantizedVectorEngine` (Checksummed Flat `Int8` + Delta/Tombstone) | `23.46 ms` | `1.000` (Exact Oracle) | Selected default for Phases 16–27 (`~54x` faster index build than Kotlin HNSW, `< 4 MB` per 10k items) |
| `HnswVectorEvaluator` (Pure-Kotlin HNSW) | `1,274.76 ms` | `0.985` | Retained for Phase 28 50k–100k partitioning & latency ablation |

---

## 3. Privacy & Supply-Chain Integrity Check

- **Merged Release Manifest (`app/build/intermediates/merged_manifest/release/`):** Confirmed zero `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM` permissions.
- **Data Preservation:** Non-destructive `MIGRATION_2_3` preserves all v1.4.x `screenshots`, `ocr_documents`, `screenshot_fts`, `embeddings`, `extracted_entities`, `collections`, `reminders`, and `memory_clusters`.
