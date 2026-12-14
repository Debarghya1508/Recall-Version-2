# Recall 2.0 Qualification Report — Multimodal Vision & Document Understanding (Phase 17)

> **Scope:** Phase 17 deliverables (`ADR-032`): Optional `VisionEmbeddingProvider` & commercial license registry, isolated visual semantic vector RRF fusion, visual attribute & background polarity matching, `DocumentLayoutAnalyzer`, grapheme-cluster-safe page-aware `TextChunker`, Room `MIGRATION_3_4`, and `ml-eval/multimodal_benchmark.py`.  
> **Qualification Date:** 2026-12-15  
> **Reference Hardware:** Physical `OPPO CPH2737` (Android 16, `arm64-v8a`) + Host JVM (Windows 11, Temurin JDK 21)

---

## 1. Qualification Status Matrix

| Component / Capability | Highest Verified Status | Evidence Summary |
| :--- | :--- | :--- |
| **Room `v3 -> v4` (`MIGRATION_3_4`) & `v1 -> v4` Chain** | **Physically Qualified** | `ScreenshotDaoTest` (`7/7` passed on `CPH2737`), schema exported to `4.json` (`41,320` bytes) |
| **Document Layout Analyzer (7 types + Provenance + Reading Order)** | **Unit-Tested** | `MultimodalAndDocumentLayoutTest`: band reading order, `BlockRegionRole`, provenance `DocumentFieldPair`s |
| **Unicode Grapheme-Safe & Page-Aware Chunking (`TextChunker`)** | **Unit-Tested** | `MultimodalAndDocumentLayoutTest`: surrogate/combining-safe prefixes & multi-page chunk emission |
| **License Allowlist Gate (`ModelLicenseRegistry`) & Missing-Pack Fallback** | **Unit-Tested** | Rejects `CC-BY-NC` / `UNVERIFIED`, returns clean `AppError.ModelError` when optional pack absent |
| **Isolated Multimodal Vector Fusion + Dark/Color Attribute Search + Page Continuity** | **Unit-Tested** | `MultimodalSearchAndContinuityTest`: RRF over separate `VisionEmbeddingProvider` namespace, `"black background and red warning"` ranking, page continuity scoring |
| **Visual Attribute Background Polarity (`DominantColorAnalyzer`)** | **Unit-Tested** | Perimeter border pixel classifier emits `"Black"` + accent `"Red"` reliably |
| **Live CLIP/SigLIP `.tflite` Model Conversion & On-Device Vision Inference Benchmark** | **Blocked (`ENV-002` + Unprovisioned Optional Pack)** | `ml-eval/multimodal_benchmark.py` + `test_multimodal.py` implemented; host Python/torch unavailable and `.tflite` dual-encoder assets intentionally excluded from core `< 60 MB` AAB |

---

## 2. Privacy, Licensing & Bundle Size Guarantees

- **Zero Cross-Space Contamination:** MiniLM OCR vectors (`dimension = 384`) and dual-encoder vision vectors (`dimension = 768`/`512`) are stored and queried under strictly separate `ModelProvenance.spaceKey` indices and combined only via RRF rank fusion in `HybridRanker`.
- **Bundle Footprint:** `app-release.aab` = `86,605,249` bytes (`+27.5 KB` vs Phase 16); **0** forbidden `INTERNET` / `ACCESS_NETWORK_STATE` / `USE_EXACT_ALARM` permissions.
