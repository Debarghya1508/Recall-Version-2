# Phase 10B Feasibility Memo — Multimodal Text-to-Image Visual Search (Post-v1.0)

> **Status:** Feasibility Assessment (Deferred from v1.0 per `ADR-007` & `LIM-002`)  
> **Scope:** Unlabelled natural-language visual search (e.g., *"That blue shirt I saved"* when OCR text contains no color or garment keywords)

---

## 1. Architectural Constraint: Embedding Space Compatibility

Recall v1.0 bundles INT8-quantized `all-MiniLM-L6-v2` (384-d) for semantic text retrieval over OCR text and `PerceptualHasher` (`dHash` + `pHash` 64-bit hashes) for visual similarity & duplicate detection (`Phase 10A`).

- **Strictly Prohibited:** Computing cosine similarity or dot products between MiniLM text embeddings and image-encoder/perceptual-hash vectors. Unaligned vector spaces produce meaningless scores.
- **Required for Text-to-Image Search:** A **jointly trained dual-encoder multimodal model** (shared normalized text + image embedding space), such as:
  - **MobileCLIP-S0 / S1** (Apple Research, TFLite/LiteRT conversion required, Apache-2.0 code / model weights license audit needed)
  - **SigLIP-base-patch16-224** (Google, Apache-2.0, quantized INT8 ~150–190 MB total for vision + text encoders)

---

## 2. Feasibility Analysis vs Recall v1.0 Product Budgets

| Metric | Recall v1.0 Budget (`PERFORMANCE.md` / `ADR-006`) | Multimodal Candidate (MobileCLIP-S0 / SigLIP INT8) | Gap / Impact |
| :--- | :--- | :--- | :--- |
| **Base AAB / APK Download Budget** | `< 60 MB` | Vision + Text encoders: `+95 MB` to `+190 MB` | Exceeds `< 60 MB` base install target (`2.5x–4x` total binary size) |
| **Peak Indexing RAM Overhead** | `< 250 MB` | Additional `~180–320 MB` peak tensor memory on top of ML Kit + MiniLM | Risk of OOM on 4 GB RAM Android 8–11 devices |
| **Per-Screenshot Inference** | `< 50 ms` embedding | Vision encoder on CPU: `~180–450 ms` per image (without NNAPI/GPU delegate) | Slows bulk ingestion throughput |
| **Storage per 10,000 Images** | ~3.84 MB text vectors | `+5.12 MB` (512-d Int8 image vectors) | Manageable once split into dedicated Room column/index |

---

## 3. Recommended Delivery Strategy (v1.1+ Play Feature / Asset Delivery)

1. **Optional On-Demand Asset Pack:** Package quantized dual-encoder text + vision `.tflite` weights via Google Play On-Demand Asset Delivery (`play-asset-delivery`), keeping v1.0 offline base APK cleanly under the `< 60 MB` budget.
2. **Separate Multimodal Index:** Store aligned 512-d Int8 visual vectors in a dedicated table (`visual_embeddings`) searched independently by `VisualQueryBranch` when the optional pack is downloaded, fused cleanly with OCR hybrid scores via RRF (`HybridRanker`).
3. **Device Tier Gating:** Require minimum 6 GB device RAM or successful NNAPI/XNNPACK warmup benchmark before enabling background image-encoder backfill.
4. **Honest UX Boundary in v1.0:** Keep `AskRecallScreen`, `SearchResultsScreen`, and `HelpAboutLicensesScreen` transparently communicating that v1.0 searches OCR text, entities, and categories, while visual similarity clustering operates inside Recall Clean (`Phase 10A`).
