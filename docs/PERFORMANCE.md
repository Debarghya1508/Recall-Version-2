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

- **Baseline Profiles** (`androidx.benchmark:benchmark-macro-junit4`) generated for Cold Start, Search scroll, and Lens zoom.
- **R8 Full Mode** shrinking/obfuscation in release builds.
- **Optional JNI NEON Dot-Product Kernel** only if Phase 12 Macrobenchmark shows Kotlin primitive scan exceeding 80 ms at 10,000 items.
