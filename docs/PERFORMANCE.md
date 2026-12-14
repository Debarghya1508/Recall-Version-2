# Performance Targets & Scalability Engineering — Recall

> **Disclaimer:** All targets below are **preliminary engineering targets** established in Phase 0—not measured results. Actual device benchmarks will be recorded honestly in Phase 12 using Android Macrobenchmark and `adb`/Perfetto profiling.

---

## 1. Reference Hardware & Scale Tiers

- **Reference Target Device Tier:** Mid-range Android 14–16 ARM64 device (e.g., Snapdragon 7-series / Tensor-class, 6–8 GB RAM, UFS storage).
- **Scale Benchmarks Required:** `100`, `1,000`, `5,000`, and `10,000` indexed screenshots.

---

## 2. Preliminary Engineering Targets

| Metric | Preliminary Target | Notes / Measurement Method |
| :--- | :--- | :--- |
| **Cold App Startup (TTID)** | `< 700 ms` | Macrobenchmark `StartupTimingMetric` with Baseline Profile |
| **Warm App Startup** | `< 250 ms` | Macrobenchmark |
| **Vector Index Warmup (10k items)** | `< 150 ms` | Background load of `3.84 MB` (`Int8` 384-dim) from Room |
| **OCR Latency (per 1080×2400 screenshot)** | `< 450 ms` P50 / `< 900 ms` P95 | ML Kit Latin+Devanagari, bounded to 2560 px max edge |
| **Embedding Latency (per chunk)** | `< 60 ms` P50 | LiteRT / MediaPipe quantized model |
| **End-to-End Indexing Throughput** | `>= 1.2 screenshots/sec` | WorkManager sequential/2-worker pipeline |
| **Hybrid Search Latency (10k items)** | **P50 `< 120 ms` / P95 `< 300 ms`** | FTS4 (`LIMIT 200`) + In-Memory Cosine + Entity + RRF |
| **Peak Search Heap Delta** | `< 35 MB` | Android Studio Profiler / `Debug.MemoryInfo` |
| **Peak Indexing Heap + Native RAM** | `< 180 MB` | Bounded bitmap decode + concurrency cap of 1–2 |
| **Database Size (10k screenshots)** | `< 85 MB` | ~3.8 MB vectors + ~25 MB OCR/FTS4 + entities/thumbs |
| **Thumbnail Cache (10k screenshots)** | `< 250 MB` | WebP quality 75, max 512 px edge (~15–25 KB each) |
| **Core AAB User Download Size** | **`< 60 MB`** | ABI splits via AAB + bundled quantized models (`ADR-006`) |
| **Battery Impact (Bulk 500-image import)** | `< 3%` battery / no thermal throttle | Respect `WorkManager` battery-not-low for large re-indexing |

---

## 3. Scaling Math Justification (10,000 Screenshots)

1. **In-Memory Vector Scan (`ADR-003`):**
   - With `384-dim` `Int8` embeddings: `10,000 × 384 B = 3.84 MB` (or with average `1.5` chunks/screenshot = `15,000 × 384 B = 5.76 MB`).
   - With `100-dim` `Float32` USE embeddings: `10,000 × 400 B = 4.00 MB`.
   - `15,000 × 384` multiply-accumulates = `5.76M` integer ops, executing in ~10–35 ms in tight primitive arrays on ARM64 ART (and <5 ms if optimized via JNI NEON in Phase 12 if needed).
2. **SQLite FTS4:**
   - Average 80 words/screenshot × 10,000 = 800k tokens (~15–25 MB FTS4 table). Prefix/AND queries with `LIMIT 200` execute in `< 20 ms`.
3. **UI Frame Stability:**
   - LazyVerticalGrid / LazyColumn uses Coil 3 disk/memory cache sized to `<= 20%` available app memory, loading `512 px` WebP thumbnails rather than full-res 1080p/1440p bitmaps.

---

## 4. Optimization Levers Reserved for Phase 12

- **Baseline Profiles** (`app/src/main/baseline-prof.txt`) covering cold start, vector dot-product, hybrid ranking, query parsing, and WordPiece tokenization.
- **R8 Full Mode** shrinking/obfuscation enabled in release builds (`app/build.gradle.kts`).
- **Vector Scan Optimization (`VectorBlobCodec` + `InMemoryVectorIndex`):** Applied 4x loop unrolling in `dotProductNormalizedInt8` and cached a flat `@Volatile Array<VectorEntry>` snapshot eliminating per-query list flattening allocations.
- **JNI NEON Kernel Status:** Deferred — pure JVM 10,000-item Int8 scan achieved `6.66 ms` P95 in host benchmarks; JNI NEON remains unnecessary unless live ARM64 device Macrobenchmark exceeds 80 ms.

---

## 5. Phase 12 Observed Measurements (Host JVM & Pending Hardware)

> **Environment Note:** Measured via [ScaleAndEvaluationBenchmarkTest.kt](../core/retrieval/src/test/kotlin/com/recall/app/core/retrieval/ScaleAndEvaluationBenchmarkTest.kt) on Windows 11 / Temurin JDK 21 (384-d `Int8` synthetic corpus, deterministic 384-d embedder). **Host JVM timings are faster than mid-range ARM64 Android hardware**; live on-device Macrobenchmark (`StartupTimingMetric`, ML Kit OCR latency, LiteRT inference latency, real battery/RAM) and Python `ml-eval/` runs remain pending `ENV-001` and `ENV-002`.

| Dataset Scale (`N` items, 384-d Int8) | Warmup Time (ms) | Vector Scan P50 (ms) | Vector Scan P95 (ms) | Hybrid Search P50 (ms) | Hybrid Search P95 (ms) |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **`100`** | `0.41 ms` | `0.24 ms` | `6.26 ms` | `0.78 ms` | `1.14 ms` |
| **`1,000`** | `1.17 ms` | `0.59 ms` | `0.71 ms` | `1.82 ms` | `3.18 ms` |
| **`5,000`** | `4.23 ms` | `2.89 ms` | `3.54 ms` | `4.85 ms` | `5.48 ms` |
| **`10,000`** | `8.89 ms` | `6.32 ms` | `6.66 ms` | `8.21 ms` | `9.45 ms` |

### Observed Offline Component Quality Checks (Kotlin Evaluation Suite)
- **Category Accuracy (12-class synthetic sample):** `0.917` (`11/12`)
- **Entity Type Extraction Recall (`PNR`, `AMOUNT`, `UPI_ID`, `PHONE`, `EMAIL`, `URL`, `DEADLINE`):** `1.000` (`7/7`)
- **Hybrid Search (`eval_queries`):** `Recall@1 = 1.000`, `MRR@10 = 1.000`, `nDCG@10 = 1.000`
- **Template-Receipt Duplicate Guardrail FPR (`DuplicateFinderTest`):** `0.000` on identical layout hashes with differing `TXN_ID`/`AMOUNT`

---

## 6. Verified Physical ARM64 & API 36 (16 KB) Hardware Measurements

| Environment | Suite / Measurement | Observed Result |
| :--- | :--- | :--- |
| **OPPO CPH2737 (`arm64-v8a`, Android 16)** | `LiteRtTextEmbedderTest` (`connectedDebugAndroidTest`) | **`1/1` passed (`0.435s`)** — bundled `all-MiniLM-L6-v2-int8.tflite` |
| **OPPO CPH2737 (`arm64-v8a`, Android 16)** | `ScreenshotDaoTest` (`connectedDebugAndroidTest`) | **`2/2` passed (`0.183s`, `0.074s`)** |
| **OPPO CPH2737 (`arm64-v8a`, Android 16)** | `HybridSearchBenchmarkTest` (1,000 synthetic items) | **`1/1` passed (`7.489s`)** |
| **OPPO CPH2737 (`arm64-v8a`, Android 16)** | R8 Release APK Cold Start (`am start -W`) & Memory | **`1,069 ms` TotalTime**; **`84,710 KB` (`~82.7 MB`) `TOTAL PSS`** (`Java Heap 4,488 KB`, `Native Heap 4,976 KB`) |
| **Emulator `recall_api36_ps16k` (16 KB `16384` Kernel)** | `LiteRtTextEmbedderTest` / `ScreenshotDaoTest` / `HybridSearchBenchmarkTest` | **`4/4` passed** (`2.586s` / `0.918s`+`0.117s` / `12.011s`) |

---

## 7. Phase 16 Persistent Vector Engine & HNSW Evaluation (Observed)

Measured via [VectorIndexEngineTest.kt](../core/retrieval/src/test/kotlin/com/recall/app/core/retrieval/VectorIndexEngineTest.kt) (`1,000` L2-normalized 384-d `Int8` vectors on Temurin JDK 21) and physical hardware instrumentation (`OPPO CPH2737`, Android 16):

| Measurement / Benchmark | Engine / Configuration | Observed Result |
| :--- | :--- | :--- |
| **1,000-Vector Index Build** | `PersistentQuantizedVectorEngine` (binary `RCV2` + `CRC32`) | **`23.46 ms`** (exact recall `1.000`) |
| **1,000-Vector Graph Build + Search** | `HnswVectorEvaluator` (pure Kotlin, 384-d `Int8`) | **`1,274.76 ms`** build, **`Recall@10 = 0.985`** vs exact oracle |
| **Concurrent LiteRT Stress Test (`CPH2737`)** | `LiteRtTextEmbedderTest` (`8` concurrent coroutines + `inferenceMutex`) | **`2/2` passed** (deterministic parity vs sequential baseline) |
| **Database Migration & Recovery (`CPH2737`)** | `ScreenshotDaoTest` (`MIGRATION_2_3`, stale claims, 3k rows) | **`6/6` passed** |
| **1,000-Item Hybrid Benchmark (`CPH2737`)** | `HybridSearchBenchmarkTest` (`PersistentQuantizedVectorEngine`) | **`1/1` passed** |

> **Architecture Decision (`ADR-031`):** Retained `PersistentQuantizedVectorEngine` as the default Phase 16 production engine (`54x` faster build time, exact recall, minimal disk/RAM overhead at 1k–10k items), while keeping `HnswVectorEvaluator` benchmarked for Phase 28 50k–100k partitioning evaluation. Live R8 cold-start PSS post-startup-deferral (`STARTUP_SWEEP_DELAY_MS = 2,200L`) will be re-profiled on `CPH2737` alongside Phase 17/28 Macrobenchmark.
