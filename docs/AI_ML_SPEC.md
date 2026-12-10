# AI/ML & Information Retrieval Specification — Recall

> **Parent Spec:** [RECALL_MASTER_SPECIFICATION.md](RECALL_MASTER_SPECIFICATION.md)  
> **ADRs:** [DECISIONS.md](DECISIONS.md) | **Schema:** [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md)

---

## 1. Capability Boundary: OCR-Text Retrieval vs Multimodal Visual Search

Recall explicitly separates capabilities by modality (`ADR-007`):
- **v1.0 OCR + Semantic Text + Entity Retrieval:** Answers queries whose evidence appears in recognized text, extracted entities, category labels, or timestamps (e.g., *"Train ticket from last week"*, *"UPI payment of 500 rupees"*, *"AI internship with a December deadline"*, *"Python code for binary search"*, *"Hotel booking for my Shimla trip"*, *"How much did I pay for my flight?"*, *"Find duplicate payment receipts"*).
- **v1.1+ Multimodal Text-to-Image Search (Deferred / Feasibility-Gated):** Queries over purely visual attributes absent from OCR text (e.g., *"That blue shirt I saved"* when neither `"blue"` nor `"shirt"` appears in text) require a dual-encoder aligned image+text embedding space (MobileCLIP / SigLIP / EmbeddingGemma-2). Recall **never** compares incompatible text and image embedding spaces directly.

---

## 2. Module 2: Offline OCR Pipeline

- **Engine:** Bundled Google ML Kit Text Recognition v2 (`com.google.mlkit:text-recognition:16.0.1` + `com.google.mlkit:text-recognition-devanagari:16.0.1`).
- **Supported Scripts (v1.0):** Latin (English, hinged Hinglish/Latinized Indian text, URLs, code) and Devanagari (Hindi, Marathi, Nepali, etc.).
- **Explicitly Unsupported Scripts (v1.0):** Bengali (`bn`), Tamil, Telugu, Kannada, Malayalam, Gurmukhi, Gujarati, Arabic, etc. Documented in Settings/Help (`ADR-005`).
- **Preprocessing:**
  1. Decode with `BitmapFactory.Options.inJustDecodeBounds` -> compute `inSampleSize` so `max(width, height) <= 2560 px`.
  2. Apply EXIF orientation matrix (`ExifInterface`) so bounding boxes match display coordinates.
  3. Run Latin recognizer and Devanagari recognizer; deduplicate overlapping text blocks via IoU (> 0.6) preferring higher alphanumeric/Devanagari script density.
- **Outputs:**
  - `rawText`: Preserved line-by-line text for Recall Lens & code readability.
  - `normalizedText`: Unicode NFKC, collapsed whitespace, standardized currency symbols (`Rs.`/`INR` -> preserved alongside `₹` alias tokens for search).
  - `blocks` / `lines` / `elements`: Stored with normalized `[0f..1f]` bounding boxes + `ocrEngineVersion`.

---

## 3. Module 3: Semantic Embedding Pipeline

- **Runtime:** **LiteRT** (`com.google.ai.edge.litert:2.3.2`, Apache 2.0, 16 KB page-size aligned) or **MediaPipe Tasks Text** (`tasks-text`, Apache 2.0, 16 KB aligned). Legacy `org.tensorflow:tensorflow-lite` is prohibited (`ADR-006`).
- **Phase 4 Candidate Evaluation Matrix:**
  1. **Candidate A (Baseline Lean):** `universal_sentence_encoder.tflite` (~6.1 MB, 100-dim, Apache 2.0). Lowest APK footprint (<30 MB total AAB); English-focused.
  2. **Candidate B (Primary Quality Target):** INT8-quantized `all-MiniLM-L6-v2` (~23 MB, 384-dim, Apache 2.0). Strong English & code/receipt semantic quality while keeping total AAB < 50 MB.
  3. **Candidate C (Multilingual Post-v1.0 / Asset Pack):** `multilingual-e5-small` INT8 or `EmbeddingGemma` (~120–200 MB) evaluated only as an optional Play Asset Delivery pack if size exceeds 60 MB.
- **Chunking & Token Limits:**
  - If `tokenCount <= maxSeqLen` (e.g., 128 or 256 WordPiece tokens), produce 1 screenshot-level embedding (`title/top-blocks + entities + body`).
  - For dense screenshots (`tokenCount > maxSeqLen`), split along OCR block boundaries into overlapping chunks (`stride = 32 tokens`) and store both a **screenshot summary embedding** (mean-pooled L2-normalized chunk vectors) and up to `N <= 8` **chunk embeddings**.
- **Storage Quantization:** L2-normalize `Float32` vector -> quantize per-vector to `Int8` (`scale = maxAbs / 127f`) for 4x RAM/DB reduction (`384 bytes` per vector) with <1% cosine precision loss (validated in Phase 4).
- **Versioning:** Every embedding row records `modelId`, `modelVersion`, and `dimension`. Model bumps trigger low-priority WorkManager re-indexing without blocking lexical search.

---

## 4. Module 4: Hybrid Retrieval Engine

### 4.1 Query Understanding (`QueryParser`)
Extracts structured facets deterministically from natural language queries:
- **Exact Identifiers:** PNR (10-digit IRCTC / 6-char airline alphanumeric), UPI IDs (`name@bank`), Transaction/UTR IDs (12–22 digits), emails, URLs, tracking numbers.
- **Numerical / Monetary Constraints:** `500 rupees`, `₹1485`, `under 1000`, `above 500` -> normalized `AmountConstraint(min, max, exact, currency)`.
- **Temporal Constraints:** Relative (`today`, `yesterday`, `last week`, `this month`, `last 30 days`) and named (`December`, `Dec 2026`, `Nov 15`). Queries default to matching **both** `capturedAtEpochMs` and extracted `contentDateEpochMs`, unless phrased explicitly (`"captured last week"` vs `"deadline in December"`).
- **Category Hints:** Keywords mapping to smart categories (`train`/`flight`/`hotel` -> Travel; `UPI`/`paid`/`receipt` -> Payments; `internship`/`job` -> Career; `code`/`python` -> Programming).

### 4.2 Multi-Signal Candidate Generation & Fusion
1. **Lexical Branch (`Room @Fts4`):** Query tokenized `ocr_text` + `entity_tokens` (`LIMIT 200`). Compute Kotlin **BM25-approximation** using term frequency, inverse document frequency, and field weights (`entity_tokens: 2.0x`, `top_blocks: 1.3x`, `body: 1.0x`).
2. **Semantic Branch (`InMemoryVectorIndex`):** Compute exact cosine similarity against cached L2-normalized `Int8` screenshot & chunk embeddings (`max(screenshotSim, maxChunkSim)`), returning top 200 candidates above `minSemanticThreshold` (e.g., `0.25`).
3. **Exact Entity & SQL Filter Branch:** Query `extracted_entities` and `screenshots` directly for exact IDs, amount ranges, category IDs, and date windows (`capturedAt` vs `contentDate`).
4. **Reciprocal Rank Fusion (RRF):**
   $$\text{RRF}(d) = \sum_{b \in \{\text{lex, sem, ent}\}} \frac{w_b}{k + \text{rank}_b(d)}, \quad k = 60$$
   with initial default weights `w_ent = 1.6`, `w_lex = 1.2`, `w_sem = 1.0` (tuned on validation split in Phase 12).
5. **Context-Aware Reranking & Guardrails:**
   - **Exact Constraint Gate:** If query contains a specific PNR/Txn ID/exact monetary amount, documents lacking that exact/near-exact entity are heavily penalized (`× 0.25`) so semantic similarity never surfaces a wrong ₹5000 receipt for a `"500 rupees"` query.
   - **Temporal Boost:** Boost items matching extracted `contentDate` when query asks for deadlines/events/trips.
   - **Relevance Threshold:** Drop results below `minFinalScore`; return typed `EmptyReason` (`NO_INDEXED_ITEMS`, `LOW_CONFIDENCE`, `SENSITIVE_EXCLUDED`) for clear empty states.
   - **Explainability:** Attach `List<MatchReason>` (`EXACT_AMOUNT`, `EXACT_ID`, `LEXICAL_SNIPPET`, `SEMANTIC_CONCEPT`, `DATE_MATCH`, `CATEGORY_MATCH`) rendered as UI chips.

---

## 5. Module 5: Smart Collections (Multi-Label Classifier)

- **12 Categories:** `PAYMENTS_FINANCE`, `TRAVEL`, `EDUCATION`, `CAREER_INTERNSHIPS`, `SHOPPING`, `FOOD_RECIPES`, `PROGRAMMING_CODE`, `DOCUMENTS`, `CONVERSATIONS`, `ENTERTAINMENT`, `SENSITIVE_INFO`, `MISCELLANEOUS`.
- **Hybrid Classification:**
  1. **Entity & Structural Rules (High Precision):** e.g., UPI ID / UTR / ₹ + `"Paid to"` -> `PAYMENTS_FINANCE`; PNR / Boarding Pass / Flight code -> `TRAVEL`; `def ` / `{}` / syntax tokens + monospace layout -> `PROGRAMMING_CODE`; OTP / Aadhaar / PAN / CVV / password keywords -> `SENSITIVE_INFO`.
  2. **Prototype / Linear Classifier over Text Embeddings:** Lightweight logistic/cosine prototype weights trained offline on synthetic validation split (shipped as small JSON/weights asset, <50 KB).
  3. Multi-label output: assign all categories exceeding per-category calibrated threshold (or `MISCELLANEOUS` if none exceed threshold). Manual user overrides are locked (`isUserLocked = true`) so re-indexing never reverts them.

---

## 6. Module 6 & 7: Entity Extraction & Deadline Detection

All 11 required entity types use deterministic regex + contextual validation + OCR bounding-box alignment:
- **Phone:** E.164 & Indian 10-digit (`+91` / `[6-9]\d{9}`) excluding 10-digit PNR/bank numbers via context tokens (`Call`, `Mob`, `Tel`, `+91`).
- **Email / URL:** RFC-lite email & HTTP(S)/domain URLs.
- **Currency & Amount:** `₹`, `INR`, `Rs.`, `$`, `USD`, `EUR` with Indian (`1,48,500`) & Western (`1,485.00`) grouping. Context tags (`Total`, `Paid`, `Fare`, `Price`) boost confidence.
- **UPI ID:** `[a-zA-Z0-9._-]{2,}@[a-zA-Z]{2,}` validated against known VPA PSP handles (`okicici`, `okaxis`, `ybl`, `paytm`, `ibl`, `axl`, etc.) -> high confidence; unknown handles -> `LOW_CONFIDENCE / SUGGESTED` (to avoid confusing emails).
- **Transaction ID / UTR:** 12-digit UPI Ref / UTR / `Txn ID` / `Order ID` anchored to nearby keywords (`UTR`, `Ref No`, `Transaction ID`, `Order #`).
- **PNR:** 10-digit IRCTC PNR (anchored to `PNR`) or 6-char airline PNR (anchored to `PNR` / `Booking Ref`).
- **Tracking ID:** Courier patterns (BlueDart, Delhivery, Amazon, FedEx, India Post) anchored to `Tracking` / `AWB`.
- **Date/Time & Deadlines:** ISO, `DD/MM/YYYY`, `15 Dec 2026`, `6:30 PM`; marked `DEADLINE` when anchored to `last date`, `deadline`, `apply by`, `due`, `expires`, `departure`, `check-in`.
- **Organization Name:** Heuristic extraction from header/merchant lines (`Paid to X`, `From X`, known domains/templates).

Every entity stores `confidence` (`HIGH`, `MEDIUM`, `LOW`) and `sourceBlockId` + bounding box.

---

## 7. Module 8: Ask Recall (Extractive QA — No LLM)

1. **Intent Classification:** `AMOUNT_TOTAL`, `AMOUNT_SINGLE`, `DATE_DEADLINE`, `IDENTIFIER_LOOKUP` (PNR/UPI/Tracking/Wi-Fi), `CONTACT_LOOKUP`, `COUNT_QUERY`, `FALLBACK_SEARCH`.
2. **Evidence Retrieval:** Strip question words, run `HybridSearchEngine` with extracted entity/category/temporal constraints.
3. **Deterministic Extraction & Aggregation:**
   - Single-item queries (*"How much did I pay for my train ticket?"*): pick top-scoring receipt/ticket with `AMOUNT` entity tagged `Total`/`Fare`/`Paid` -> `"₹1,485"` + source screenshot + highlighted bounding box.
   - Multi-item queries (*"How much did I spend on travel?"*): sum deduplicated transactions (deduped by Txn ID / SHA-256!) and explicitly list the exact receipts summed so the user can verify.
   - **Safety Gate:** If top evidence confidence is below threshold or conflicting amounts lack disambiguation, return *"Couldn't confirm an exact answer—here are the most relevant screenshots"* with top matches. Never guess.

---

## 8. Module 9 & 10A: Connected Memories & Recall Clean

### Connected Memories (`MemoryGraphEngine`)
Builds weighted undirected edges between screenshots `A` and `B`:
- Shared unique entity (same PNR, Booking ID, Order ID): `+0.70`
- Shared Organization + temporal proximity (<= 72 hours): `+0.45`
- Compatible activity pair (`Travel` + `Payments` or `Travel` + `Documents` within <= 72h, e.g., flight + hotel + cab): `+0.35`
- High semantic cosine similarity (`>= 0.72`) + temporal proximity (<= 7 days): `+0.30`
- **Anti-Merge Guardrail:** Two screenshots from the same category alone (e.g., two unrelated UPI payments) NEVER exceed cluster threshold (`>= 0.65`) without a shared entity, org, or semantic topic. Rejected clusters persist pair rejections in `rejected_memory_pairs`.

### Recall Clean (`DuplicateFinder`)
1. **Exact Duplicates:** Identical `sha256` (if multiple references exist).
2. **Near Duplicates:** `dHash` (64-bit gradient hash) + `pHash` (64-bit DCT hash) Hamming distance `<= 6` AND same aspect ratio (`|ar1 - ar2| < 0.05`).
3. **Template Guardrail (Critical):** Two UPI receipts from the same app share layout, yielding low perceptual hash distance! Therefore, if both images have OCR text with **distinct** `TXN_ID` or `AMOUNT` or `TIMESTAMP` entities, they are **NOT** flagged as near-duplicates!
4. **Clutter Signals:** Screenshots containing `OTP` tokens older than 48h, or expired `DEADLINE` items older than 30 days—always surfaced as *suggestions*, never auto-deleted.

---

## 9. Research-Grade AI/ML Evaluation Methodology (Phase 12)

Evaluated reproducibly in `ml-eval/` (Python, PyTorch, NumPy, scikit-learn) using strictly separated splits:
- **Dataset Plan:** 600–1,000 synthetic + consented screenshots generated/collected across all 12 categories, varied text densities (sparse code/UI to dense invoices), Latin + Devanagari + mixed Hinglish, and controlled near-duplicate perturbations (crops, JPEG compression, overlay crops) + template-similar distinct receipts.
- **Data Split & Anti-Leakage:** `60% train/tuning` (for RRF weights, threshold calibration, classifier prototypes), `20% validation`, `20% held-out test`. Screenshot clusters/templates are grouped by source template before splitting so no duplicate or template leak crosses splits.
- **Baselines Compared (Same Test Queries):**
  1. Exact substring/keyword matching
  2. Full-text lexical search (SQLite FTS4 + BM25)
  3. Dense semantic retrieval only
  4. Hybrid retrieval with RRF
  5. Hybrid retrieval with RRF + Entity-Aware Reranking (Recall full engine)
- **Metrics Measured & Reported Honestly:**
  - Retrieval: `Recall@1`, `Recall@5`, `Recall@10`, `Precision@5`, `MRR@10`, `nDCG@10` across query types (exact ID, conceptual, temporal, numerical, multi-constraint, ambiguous).
  - OCR: `CER` (Character Error Rate), `WER` (Word Error Rate) on ground-truth synthetic renders.
  - Entity Extraction: Per-entity `Precision`, `Recall`, `F1`.
  - Smart Collections: Per-class F1 & `Macro F1`.
  - Recall Clean: Duplicate `Accuracy`, `Precision`, `False Positive Rate` on template-similar receipts.
  - Runtime: Cold/warm inference latency, P50/P95 search latency, RAM & battery drain on device (`Android Macrobenchmark`).
