# Product Requirements Document (PRD) — Recall

> **Parent Spec:** [RECALL_MASTER_SPECIFICATION.md](RECALL_MASTER_SPECIFICATION.md)  
> **UI/UX Spec:** [DESIGN_SYSTEM.md](DESIGN_SYSTEM.md) | **AI/ML Spec:** [AI_ML_SPEC.md](AI_ML_SPEC.md)

---

## 1. Target Personas

1. **Aarav (College Student / Intern Applicant):** Saves internship posts, scholarship deadlines, code snippets, lecture slides, and Wi-Fi passwords. Needs deadline reminders and fast conceptual/keyword recall.
2. **Priya (Working Professional / Frequent Traveler):** Accumulates UPI receipts, flight/train PNR confirmations, hotel bookings, and reimbursement invoices. Needs exact PNR/amount search, trip grouping (Connected Memories), and duplicate cleanup.
3. **Rohan (Everyday Shopper / Researcher):** Saves product listings, recipes, book recommendations, and sensitive IDs/OTPs. Needs privacy lock, sensitive search exclusion, and clean collections.

---

## 2. Functional Requirements & Acceptance Criteria

### Module 1: Screenshot Ingestion (`FR-ING`)
- **`FR-ING-01` Photo Picker Multi-Import:** Users can select one or multiple screenshots via `PickMultipleVisualMedia`.
  - *Acceptance:* Works without storage permissions; queues all selected URIs into a persistent WorkManager pipeline.
- **`FR-ING-02` Share Intent Integration:** Recall registers `ACTION_SEND` and `ACTION_SEND_MULTIPLE` (`image/*`) in `AndroidManifest.xml`.
  - *Acceptance:* Sharing 1–50 images from Gallery/Browser/UPI app immediately ingests them into app-private staging storage (since Share URI grants are transient) and shows non-blocking progress.
- **`FR-ING-03` Synthetic Demo Dataset:** First-time users can explore Recall with 6–8 bundled realistic synthetic screenshots (UPI receipt, IRCTC-style train ticket, internship flyer, Python snippet, hotel booking, restaurant menu) without granting media access.
  - *Acceptance:* Demo items are tagged `isDemo = true` and can be cleared in one tap from Settings or Home.
- **`FR-ING-04` Incremental & Deduplicated Indexing:** Compute SHA-256 of image bytes before creating full pipeline work; skip exact URI/hash duplicates unless file modified (`lastModified` / hash changed).
  - *Acceptance:* Re-importing the same screenshot does not create duplicate database entries or duplicate image copies.
- **`FR-ING-05` Lifecycle & Error Recovery:** Support progress percentage, cancellation, retry of failed items, and graceful handling of deleted/moved/inaccessible/corrupted files (`MEDIA_UNAVAILABLE`, `DECODE_FAILED`).
- **`FR-ING-06` MediaStore Discovery (v1.1+ Deferred):** Excluded from v1.0 manifest (`ADR-002`); planned only behind explicit Play Console approval.

### Module 2: Offline OCR Intelligence (`FR-OCR`)
- **`FR-OCR-01` On-Device Execution:** Run bundled ML Kit Text Recognition v2 (Latin + Devanagari) completely offline.
- **`FR-OCR-02` Hierarchical Geometry:** Persist `rawText`, `normalizedText`, `blocks`, `lines`, `elements`, confidence (where exposed), script tag, and pixel/normalized `Rect` bounding boxes.
- **`FR-OCR-03` Resolution & Orientation Handling:** Respect EXIF orientation, downsample safely above max dimension (e.g., 2560 px) to avoid OOM while preserving OCR legibility, and map bounding boxes back to canonical display coordinates.
- **`FR-OCR-04` Script Scope & Reprocessing:** Support Latin and Devanagari; explicitly document Bengali and other unsupported scripts in Help/Settings (`ADR-005`). Store `ocrEngineVersion` to allow background re-OCR on engine updates.

### Module 3: Semantic Intelligence (`FR-SEM`)
- **`FR-SEM-01` Screenshot & Block Embeddings:** Generate L2-normalized dense embeddings at screenshot level (summary/title + full OCR) and chunk/block level for long screenshots (> token limit) with overlapping meaningful chunking.
- **`FR-SEM-02` Model Versioning & Reindexing:** Store `modelId`, `modelVersion`, `dimension`, and `quantizationType`. When bundled model version changes, queue low-priority background re-embedding without deleting existing lexical search availability.
- **`FR-SEM-03` Resource Efficiency:** Lazy-initialize model off main thread; cache interpreter; support thermal/battery throttling via WorkManager constraints.

### Module 4: Hybrid Retrieval Engine (`FR-RET`)
- **`FR-RET-01` Query Understanding:** Parse user queries into:
  - Lexical tokens,
  - Semantic query vector,
  - Exact entity constraints (PNR, UPI ID, Txn ID, phone, email, currency/amount operators like `500 rupees`, `under 1000`),
  - Temporal constraints (`last week`, `December`, `yesterday`, explicit month/year) distinguishing **capture date** (`capturedAtEpochMs`) vs **extracted content date** (`contentDateEpochMs`),
  - Category filters (`Payments`, `Travel`, etc.).
- **`FR-RET-02` Fusion & Reranking:** Fuse FTS4 lexical ranks, dense vector cosine ranks, and exact entity hits via Reciprocal Rank Fusion (RRF), then apply context-aware reranking (exact ID boost, temporal proximity boost, confidence gating).
- **`FR-RET-03` Precision Guardrails & Explainability:** Exact identifiers (PNR, Txn ID, amounts, dates) never rely solely on semantic similarity. Every result displays match reason chips (e.g., `Matched ₹500`, `OCR Text`, `Semantic Match`, `Captured Last Week`).
- **`FR-RET-04` Thresholded Empty States:** Suppress low-confidence noise below configurable relevance thresholds; show helpful suggestions when nothing qualifies.
- **`FR-RET-05` Multimodal Visual Query Boundary:** Clearly communicate in UI help/empty states when a query requires visual-only color/object matching not present in OCR text (deferred to v1.1+ `ADR-007`).

### Module 5: Smart Collections (`FR-COL`)
- **`FR-COL-01` 12 Built-in Categories:** Payments & Finance, Travel, Education, Career & Internships, Shopping, Food & Recipes, Programming & Code, Documents, Conversations, Entertainment, Sensitive Information, Miscellaneous.
- **`FR-COL-02` Multi-Label & Manual Control:** Screenshots may belong to multiple categories with confidence scores. Users can override categories, pin favorites, and create custom collections.
- **`FR-COL-03` Sensitive Preview Protection:** Screenshots tagged `Sensitive Information` (e.g., Aadhaar/PAN/OTP/bank card/passwords detected by rules) have thumbnails blurred by default in collection previews and are excluded from global search unless unlocked/enabled in Privacy Settings.

### Module 6: Recall Lens & Entity Extraction (`FR-LEN`)
- **`FR-LEN-01` Interactive Overlay:** Render tappable/selectable bounding boxes aligned with the screenshot image (supporting pinch-to-zoom & pan).
- **`FR-LEN-02` Structured Entities:** Extract Phone, Email, URL, Date/Time, Monetary Amount & Currency, UPI ID, Transaction ID, PNR, Tracking ID, Organization Name, and Potential Deadlines.
- **`FR-LEN-03` Provenance & Confidence:** Every extracted entity links to `screenshotId`, `blockId`/`lineId`, character offsets, bounding box, `confidence`, and `extractionMethod` (`REGEX`, `PATTERN_CONTEXT`, `HEURISTIC`). Ambiguous/low-confidence extractions show `"Suggested — verify before acting"` badge rather than verified styling.
- **`FR-LEN-04` Smart Actions (User-Confirmed):** One-tap copy, open URL (`ACTION_VIEW`), dial phone (`ACTION_DIAL`), compose email (`ACTION_SENDTO`), share text, or create reminder—always requiring explicit tap confirmation.

### Module 7: Recall Remind (`FR-REM`)
- **`FR-REM-01` Deadline Suggestions:** Detect candidate deadlines/events (e.g., `"Apply before 15 Dec"`, `"Departure: 24 Nov 06:30"`) and surface a non-intrusive suggestion card on the screenshot and Reminders screen.
- **`FR-REM-02` Explicit Confirmation:** Never auto-schedule notifications without user tap on "Set Reminder". Users can edit title, date/time, and lead time, or dismiss/delete.
- **`FR-REM-03` Resilient Local Notifications:** Request `POST_NOTIFICATIONS` at contextually appropriate time; use WorkManager / `AlarmManager` (`ADR-010`); survive device reboot (`BOOT_COMPLETED`) and timezone changes (`TIMEZONE_CHANGED`).

### Module 8: Ask Recall (`FR-ASK`)
- **`FR-ASK-01` Offline Extractive QA:** Answer factual questions (e.g., *"How much did I pay for my train ticket?"*, *"What is my PNR for the Goa trip?"*, *"When is the AI internship deadline?"*) using deterministic query routing + hybrid retrieval + entity aggregation + templated response.
- **`FR-ASK-02` Grounded Evidence:** Every answer cites >=1 source screenshot, highlights the exact matching bounding box when opened, and displays confidence.
- **`FR-ASK-03` No Fabrication:** When no confident answer is extracted, clearly state *"I couldn't confirm an exact answer—here are the closest screenshots"* and list top candidates.

### Module 9: Connected Memories (`FR-MEM`)
- **`FR-MEM-01` Relationship Graph:** Link screenshots using shared entities (same PNR/order ID/org/location), temporal proximity (e.g., 48–72h window), compatible categories (Flight + Hotel + UPI receipt), and semantic similarity.
- **`FR-MEM-02` Conservative Precision:** Avoid merging unrelated items (e.g., two different UPI payments in the same week with no shared merchant/context); require multi-signal threshold before proposing a cluster.
- **`FR-MEM-03` User Control:** Present suggested memory bundles for user to **Accept**, **Rename/Edit**, or **Reject** (rejected pairs are persisted so they are not re-suggested).

### Module 10 & 11: Visual Intelligence & Recall Clean (`FR-CLN`)
- **`FR-CLN-01` Exact & Near-Duplicate Detection:** Detect exact duplicates (SHA-256) and near-duplicates (`dHash`/`pHash` Hamming distance + aspect ratio + capture proximity).
- **`FR-CLN-02` Clutter Analysis:** Identify large/old temporary screenshots (OTPs, expired boarding passes, repeated captures) and compute potential storage savings.
- **`FR-CLN-03` Safe User-Confirmed Cleanup:** Never auto-delete. Removing from Recall index uses atomic DB delete; deleting original gallery media (when accessible via MediaStore URI) invokes `MediaStore.createDeleteRequest()` system consent dialog.
- **`FR-CLN-04` Visual Clustering (v1.0) vs Text-to-Image (v1.1+):** Cluster visually similar/text-sparse screenshots using perceptual hashes/visual features in v1.0; keep text-to-image multimodal search separated in v1.1+ (`ADR-007`).

### Module 12: Privacy & Security (`FR-SEC`)
- **`FR-SEC-01` Offline Guarantee:** Zero network calls; no `INTERNET` permission.
- **`FR-SEC-02` Biometric App Lock:** Optional `BiometricPrompt` lock (with device credential fallback) protecting app entry + immediate lock on background timeout.
- **`FR-SEC-03` Sensitive Search Exclusion & Honest Vault Copy:** Exclude `Sensitive` screenshots from default search, Ask Recall, and Connected Memories unless explicitly unlocked/toggled. Clearly inform users that system gallery originals are managed by the device Gallery app.
- **`FR-SEC-04` User Data Sovereignty:** One-tap "Delete Search Index & App Data" and per-screenshot removal; no telemetry or analytics.

---

## 3. Non-Goals for v1.0

- Cloud sync, user accounts, or cross-device backup server.
- Generative LLM chat / free-form summarization on device.
- Automatic background scraping of the entire phone gallery (`READ_MEDIA_IMAGES`).
- Bengali / Arabic / Tamil OCR.
- Unlabelled object/color visual text-to-image search without OCR text.
