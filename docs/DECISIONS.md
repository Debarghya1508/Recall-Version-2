# Architecture Decision Records (ADRs)

This document records resolved architectural decisions, trade-offs, and resolutions for conflicting requirements in Recall.

---

## ADR-001: Android SDK Targets & 16 KB Memory Page Size Compliance
- **Status:** Accepted
- **Context:** Google Play mandates `targetSdk >= 36` (Android 16) for new apps and updates starting August 31, 2026, and mandates 16 KB ELF memory page-size alignment for all 64-bit native libraries (`.so`) on devices targeting API 35+ (enforced February 1, 2027). Meanwhile, modern Compose/Photo Picker backports and hardware Keystore features require a stable baseline `minSdk`.
- **Decision:** Set `compileSdk = 36`, `targetSdk = 36`, and `minSdk = 26` (Android 8.0). All dependencies containing native `.so` files (ML Kit, LiteRT / ONNX Runtime) must be verified for 16 KB alignment via `readelf` / APK Analyzer before release.
- **Consequences:** Covers >96%+ of active consumer Android devices, avoids legacy pre-API-26 notification channel and Keystore quirks, and guarantees Play Store compliance through 2026–2027+.

---

## ADR-002: Permissionless Ingestion in v1.0 vs Broad MediaStore Access
- **Status:** Accepted
- **Context:** Module 1 requests Photo Picker, Share Intent, and MediaStore screenshot discovery, while Section 9 directs preferring permissionless Photo Picker and Share Intent initially and only using broad media access if justified and Play-eligible. Google Play's Photo and Video Permissions Policy strictly rejects `READ_MEDIA_IMAGES` unless the app's *core* user-facing purpose is full gallery/photo management or cloud backup, and requires a formal Play Console declaration.
- **Decision:**
  1. **v1.0 Initial Release** implements **permissionless ingestion only**: Android Photo Picker (`PickMultipleVisualMedia`), Android Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`), and a bundled synthetic demo dataset. `READ_MEDIA_IMAGES` and `READ_MEDIA_VISUAL_USER_SELECTED` are **omitted** from `AndroidManifest.xml`.
  2. Automatic MediaStore `Screenshots/` background discovery is deferred to **v1.1+ (Post-MVP)** behind a feature flag and separate Play Console permission declaration review.
- **Consequences:** Zero runtime storage permissions in v1.0, instant user trust, and elimination of Play Store rejection risk for broad media access during initial launch. Trade-off: users explicitly pick or share screenshots rather than automatic zero-touch gallery scraping in v1.0.

---

## ADR-003: Single Persistence Engine (Room + SQLite FTS4 + Local Vector Scan) vs Room + ObjectBox
- **Status:** Accepted
- **Context:** Section 5 suggests evaluating whether maintaining both Room and ObjectBox HNSW is justified. ObjectBox uses Apache 2.0 client bindings over a proprietary source-available C++ core engine, adds a second database schema/migration surface, increases native binary size, and introduces dual-write synchronization failure modes between SQLite metadata and ObjectBox vectors.
- **Decision:** Use **Room + SQLite `@Fts4`** as the **single source of truth** in v1.0. Do **not** include ObjectBox. Store L2-normalized embedding vectors as compressed `Int8` (or `Float32`) `BLOB`s in Room's `screenshot_embeddings` / `chunk_embeddings` tables and execute exact top-K cosine similarity in an in-memory cache on a background dispatcher.
- **Rationale & Math:** For 10,000 screenshots with 384-dim `Int8` quantized embeddings, total vector RAM is `10,000 × 384 bytes ≈ 3.84 MB` (or ~15.4 MB in `Float32`; ~4 MB for 100-dim USE `Float32`). Exact brute-force dot product over 10,000 normalized vectors takes ~5–25 ms on modern ARM64 CPUs—yielding 100% exact recall, zero ANN approximation drift, atomic Room transactions, and zero dual-database inconsistency.
- **Re-evaluation Trigger:** Revisit HNSW (or SQLite-vec / JNI NEON) only if Phase 12 benchmarks show P95 vector scan latency > 80 ms at 10,000 screenshots (or ~30,000+ text-block chunks).

---

## ADR-004: `@Fts4` on Android Framework SQLite vs `@Fts5` / Bundled SQLite
- **Status:** Accepted
- **Context:** `@Fts5` requires SQLite 3.9+ and is unsupported on framework SQLite below API 24 and inconsistent across some older OEM ROMs unless `androidx.sqlite:sqlite-bundled` is shipped (adding native `.so` size and 16 KB alignment surface). `@Fts4` is universally available in Android's framework SQLite from API 11+.
- **Decision:** Use Room `@Fts4` with `AndroidSQLiteDriver` (`unicode61` tokenizer) for lexical indexing, paired with a deterministic Kotlin BM25-style / weighted-field scorer over the top FTS4 candidate set (e.g., top 200 matches).
- **Consequences:** Zero extra native SQLite binary size, universal OEM compatibility on `minSdk = 26`, and exact control over field boosting (OCR text vs extracted entities vs user notes/collection labels).

---

## ADR-005: On-Device OCR Engine & Explicit Script Scope
- **Status:** Accepted
- **Context:** Module 2 requires completely offline OCR with bounding boxes, supporting Latin and Devanagari, while explicitly documenting unsupported scripts such as Bengali.
- **Decision:** Use **bundled Google ML Kit Text Recognition v2**:
  - `com.google.mlkit:text-recognition:16.0.1` (Latin)
  - `com.google.mlkit:text-recognition-devanagari:16.0.1` (Devanagari: Hindi, Marathi, Nepali, etc.)
  Abstract behind a domain `OcrEngine` interface so future engines can be swapped without touching domain/UI logic.
- **Explicit Limitation:** Bengali (`bn`), Tamil, Telugu, Malayalam, Arabic, etc., are **not supported** by ML Kit Text Recognition v2 and are explicitly out of scope for v1.0.
- **Consequences:** Works 100% offline in airplane mode immediately after Play Store install (~8 MB per ABI via AAB splits), provides block/line/element bounding boxes, and complies with 16 KB page sizes.

---

## ADR-006: On-Device Semantic Embedding Runtime & 60 MB Download Budget
- **Status:** Accepted (Pending Phase 4 Benchmark Selection)
- **Context:** Aspirational download size target is `< 60 MB` while supporting strong semantic retrieval (English + multilingual evaluation) and 16 KB page alignment. Legacy `org.tensorflow:tensorflow-lite` lacks 16 KB alignment.
- **Decision:**
  1. Adopt **LiteRT (`com.google.ai.edge.litert:2.3.2`, Apache 2.0, 16 KB aligned)** — or **MediaPipe Tasks Text** (`tasks-text`, Apache 2.0) — as the on-device embedding runtime, avoiding legacy TFLite.
  2. Evaluate two candidate bundled models in **Phase 4** against our research evaluation dataset:
     - **Candidate A (Baseline Lean):** `universal_sentence_encoder.tflite` (~6.1 MB, 100-dim, Apache 2.0) — keeps core AAB download ~22–28 MB.
     - **Candidate B (Higher Semantic Quality):** INT8-quantized `all-MiniLM-L6-v2` (~23 MB, 384-dim, Apache 2.0) — keeps core AAB download ~40–48 MB (still < 60 MB).
     - **Candidate C (Multilingual Post-v1.0 / Asset Pack):** Multilingual encoder (`multilingual-e5-small` INT8 or `EmbeddingGemma`) evaluated as an optional Play Asset Delivery download if size > 60 MB.
  3. All embeddings stored in Room carry `modelId`, `modelVersion`, and `dimension` so model upgrades automatically trigger incremental re-indexing.

---

## ADR-007: Multimodal Text-to-Image Search Separation (v1.0 vs v1.1+)
- **Status:** Accepted
- **Context:** Prompt asks for queries like *"That blue shirt I saved"* and Module 10 asks for text-to-image search, while instructing: *"Do not compare unrelated text and image embedding spaces directly. Separate advanced multimodal capabilities from the initial release if device compatibility, model size, or licensing prevents reliable implementation."*
- **Decision:**
  - **v1.0 (Initial Release):**
    - Text queries search OCR text, extracted entities, and user/collection labels (**OCR-based text retrieval**). Queries like *"blue shirt"* succeed only if OCR text/metadata contains matching words (e.g., product title on a shopping screenshot).
    - **Recall Clean & Visual Clustering (Phase 10A)** use perceptual hashing (`dHash` / `pHash`) + optional lightweight visual-only features (no cross-space comparison with text embeddings).
  - **v1.1+ (Feasibility-Gated Phase 10B):**
    - True visual text-to-image search (unlabelled objects/colors like *"blue shirt"* with zero OCR text) requires a dual-encoder aligned multimodal model (e.g., MobileCLIP / SigLIP / EmbeddingGemma-2), which exceeds the 60 MB base APK budget (~150–400 MB) and requires NPU/memory benchmarking. It is deferred to v1.1+ (potentially via Play Asset Delivery) and clearly labeled in UI/docs so users understand OCR vs visual search boundaries.

---

## ADR-008: Ask Recall — Extractive & Deterministic QA Only in v1.0 (No LLM)
- **Status:** Accepted
- **Context:** Module 8 states: *"Use entity retrieval, deterministic logic, evidence extraction, and templated responses initially. Do not introduce a large generative language model unless its feasibility is independently established."*
- **Decision:** **No generative LLM in v1.0.** Ask Recall uses intent classification (rule + pattern + semantic query routing) -> Hybrid Retrieval -> structured entity/span extraction -> deterministic aggregation (sum, count, min/max, latest) -> templated grounded answer with clickable source screenshot and bounding-box evidence. If confidence < threshold, return top matching screenshots without fabricating an answer.

---

## ADR-009: Zero `INTERNET` Permission & Modern Security Storage (Replacing `security-crypto`)
- **Status:** Accepted
- **Context:** Module 12 mandates offline-first processing with no unauthorized network communication. Meanwhile, Google officially deprecated `androidx.security:security-crypto` (`EncryptedSharedPreferences` / `EncryptedFile`) due to keyset corruption crashes and synchronous main-thread I/O.
- **Decision:**
  1. **Zero Network Footprint:** Omit `android.permission.INTERNET` and `ACCESS_NETWORK_STATE` from `AndroidManifest.xml` in v1.0. Omit `coil-network-*` from Coil 3 dependencies. External URL actions use `Intent.ACTION_VIEW` handled by the user's browser.
  2. **Key & Preference Storage:** Use **Jetpack DataStore** for app preferences + direct **Android Keystore (`AES/GCM/NoPadding`)** for encrypting sensitive app secrets/vault metadata (never `security-crypto`).
  3. **Vault Honesty:** Recall's Biometric Lock + Sensitive Search Exclusion protects Recall's **index, extracted entities, and app-managed copies**. Original screenshots in the user's system gallery remain controlled by Android's gallery unless the user deletes them via system consent (`MediaStore.createDeleteRequest`), and UI copy will state this explicitly.

---

## ADR-010: Reminder Scheduling Compliance (`AlarmManager` vs `USE_EXACT_ALARM`)
- **Status:** Accepted
- **Context:** Google Play restricts `USE_EXACT_ALARM` strictly to apps whose *primary* core functionality is an alarm clock, timer, or calendar app. Declaring it in a screenshot productivity app causes Play Store rejection. `SCHEDULE_EXACT_ALARM` is denied by default on Android 13+/14+ and requires user redirection to Settings.
- **Decision:** Recall v1.0 **never declares `USE_EXACT_ALARM`**. By default, reminders use **WorkManager** / inexact `AlarmManager` (`setAndAllowWhileIdle` / `setWindow`) + `POST_NOTIFICATIONS` (runtime permission on API 33+), requiring zero special exact-alarm approval. If a user explicitly opts into minute-exact reminders, Recall may optionally request `SCHEDULE_EXACT_ALARM` with clear rationale and graceful fallback to inexact scheduling if denied. Reschedule all active reminders on `BOOT_COMPLETED`, `TIMEZONE_CHANGED`, and `TIME_SET`.

---

## ADR-011: Persistent Media Access Across Reboots
- **Status:** Accepted
- **Context:** Android Photo Picker URIs and Share Intent (`ACTION_SEND`) URIs can have transient read permissions that fail after app restart or device reboot, or if the user deletes the original screenshot from their gallery.
- **Decision:**
  - On Photo Picker import, attempt `contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)` and store the `sourceUri`.
  - For Share Intents (which do not support persistable URI grants) and optionally for user-enabled "App-Private Backup Copy" / thumbnail caching, store a deduplicated content-addressed thumbnail (e.g., WebP 512px max edge) and, where URI persistence is unavailable or imported via Share, an app-private copy in `filesDir/media/` (cleaned up deterministically on deletion).
  - Never create redundant duplicate copies of identical SHA-256 content. Handle `SecurityException` / `FileNotFoundException` gracefully by marking the screenshot `MEDIA_UNAVAILABLE` while preserving or offering cleanup of its indexed text/thumbnail.

---

## ADR-012: GitHub Repository & Local Toolchain Setup
- **Status:** Accepted
- **Context:** Section 11 requests connecting GitHub and creating a repository named `Recall Version 2`. Initial Phase 0 inspection found no `git`, `gh`, JDK, Gradle, or Android SDK installed locally. Following user authorization, the local development toolchain was installed and GitHub CLI was authenticated.
- **Decision:** Initialize Git locally on `main`, install user-scoped MinGit `2.56.1`, `gh 2.106.1`, Eclipse Temurin JDK `21.0.13.1`, Gradle `9.9.4`, and Android SDK (`platform-tools 37.0.4`, `platforms;android-36`, `build-tools;36.0.0`), and connect remote repository `Debarghya1508/Recall-Version-2` (private by default for commercial product safety).
- **Note on `android.exe` CLI:** Android's 2026 `android.exe` wrapper failed initializing its embedded Java 25 `jimage.dll` in this shell, so SDK packages were verified and installed directly from Google's official `dl.google.com/android/repository/repository2-3.xml` archives with `android-sdk-license` hashes computed directly from the repository XML. JDK `21.0.13.1` HTTPS connectivity was independently verified (`HTTP 200`).

---

## ADR-013: Version Catalog Pinning for `compileSdk = 36` & Kotlin `2.2.20`
- **Status:** Accepted
- **Context:** During Phase 1 Gradle verification, late-2026 AndroidX releases (`core-ktx:1.19.1`, `compose-bom:2026.11.01`, `lifecycle:2.11.1`, `navigation:2.10.2`, `androidx-hilt:1.4.0`), `hilt:2.60.1`, `kotlinx-serialization-json:1.13.0`, and `coil3:3.5.0`/`3.6.3` required `compileSdk >= 37`, `AGP >= 9.1.0`, or `kotlin-stdlib:2.4.0`.
- **Decision:** Keep the locked `compileSdk = 36`, `targetSdk = 36`, `AGP = 8.13.2`, `Gradle = 8.14.3`, and `Kotlin = 2.2.20` baseline (`ADR-001`) by pinning verified `compileSdk 36` / Kotlin `2.2` compatible artifacts in `gradle/libs.versions.toml`: `hilt = 2.58`, `androidxHilt = 1.3.0`, `composeBom = 2026.06.01`, `coreKtx = 1.18.0`, `activityCompose = 1.12.4`, `lifecycle = 2.10.0`, `navigationCompose = 2.9.8`, `coil3 = 3.3.0`, `coroutines = 1.10.2`, `serialization = 1.9.0`.
- **Consequences:** All 22 modules compile, pass `checkDebugAarMetadata`, pass `lintDebug`/`ktlintCheck`/`detekt`, and pass unit tests cleanly on JDK 21 with zero warnings or metadata mismatches. Upgrade to AGP 9.x / API 37 only via an explicit future ADR.

---

## ADR-014: Bundled Embedding Model (`all-MiniLM-L6-v2-int8`) & LiteRT `1.4.2` Runtime
- **Status:** Accepted
- **Context:** Phase 4 requires an offline, Apache 2.0-licensed, 16 KB ELF-aligned text embedding runtime and model compatible with `Kotlin 2.2.20` and Recall's `< 60 MB` core Play delivery target (`ADR-006`). During integration, `com.google.ai.edge.litert:litert:2.3.2` pulled `litert-api:2.3.2` whose `.kotlin_module` metadata was compiled with Kotlin `2.4.0`, failing compilation under Kotlin `2.2.20` (`ADR-013`).
- **Decision:**
  1. **Runtime:** Pin `com.google.ai.edge.litert:litert:1.4.2` (pure Java `litert-api:1.4.2`, Apache 2.0, zero Kotlin metadata conflicts). Direct binary inspection verified `PT_LOAD p_align = 0x4000` (16 KB compliant) on both `arm64-v8a` (`4,475,256` bytes) and `x86_64` (`6,272,848` bytes) `libtensorflowlite_jni.so`.
  2. **Bundled Model:** Bundle INT8-quantized `all-MiniLM-L6-v2-int8.tflite` (`23,719,920` bytes, 384-dim, Apache 2.0, `NeuML/all-MiniLM-L6-v2-litert`) + `vocab.txt` (`231,508` bytes, 30,522 tokens) under `:core:ai/src/main/assets/models/`, tokenized in pure Kotlin (`WordPieceTokenizer`, `[CLS]`..`[SEP]`, `maxSeqLen = 256`) and chunked block-wise via `TextChunker` (`-1` summary + up to 8 overlapping block chunks).
  3. **Storage & Re-indexing:** Store L2-normalized `Int8` quantized vectors (`INT8_L2` scale + `ByteArray`) in Room (`embeddings`), served at query time by `InMemoryVectorIndex` (`:core:retrieval`). Incremental background updates run via `ReindexEmbeddingsWorker` without re-running OCR whenever `embedding_model_version` increases.
- **Consequences & Trade-offs:** Keeps single-ABI Play delivery lean alongside bundled ML Kit OCR; trades English-focused dense semantics (`all-MiniLM-L6-v2`) over larger multilingual dense models (~95+ MB), while Devanagari/Hindi screenshots remain lexically searchable via ML Kit Devanagari OCR + SQLite `@Fts4` (`unicode61`) in Phase 5 and upgradeable later via `embedding_model_version`.

---

## ADR-015: Hybrid Retrieval Candidate Hydration & FTS4 Query Guardrails
- **Status:** Accepted
- **Context:** In Phase 5, `SearchRepositoryImpl` must return P95 < 300 ms across up to 10,000 screenshots without crashing on special punctuation (`@`, `₹`, `:`, `-`) inside SQLite `@Fts4` `MATCH`, without scanning the FTS4 virtual table via unindexed `screenshot_id` joins, and without losing exact ID/amount accuracy before Phase 7 populates `extracted_entities`.
- **Decision:**
  1. **Sanitized FTS4 Query Construction:** `QueryParser` strips FTS operators and special characters (`@`, `₹`, punctuation), splitting identifiers into safe alphanumeric/Unicode tokens joined by `OR` with prefix matching (`token*` for length >= 3).
  2. **Indexed Hydration Path:** `SearchDao.loadSearchCandidates` joins only primary-key-indexed `ocr_documents`, fetching `ocr_blocks`, `extracted_entities`, and `screenshot_categories` via indexed `IN (:ids)` batch queries rather than joining the `@Fts4` virtual table.
  3. **In-Text Fallback Constraint Matching & Vector Sync:** `ConstraintMatcher` checks both `extracted_entities` and normalized OCR text for exact IDs, monetary ranges/tolerances, and named months/days while keeping strict `0.25x` mismatch penalty (`HybridRanker`). `SearchRepositoryImpl` checks `countIndexedEmbeddings()` vs `InMemoryVectorIndex.entryCount()` so newly imported screenshots stay synced across separate `:core:media` and `:core:retrieval` modules.
  4. **Testability Interface:** Extract `UserPreferencesRepository` as an interface in `:core:datastore` backed by `DataStoreUserPreferencesRepository` so Search/Settings ViewModels test purely on the JVM.

---

## ADR-016: High-Precision Sensitive Classification & User-Locked Collection Persistence
- **Status:** Accepted
- **Context:** Phase 6 introduces 12-category multi-label classification (`RuleHybridCategoryClassifier`), custom collections, favorites, and manual category overrides (`isUserLocked`). Over-eager sensitive detection on everyday UPI/bank receipts causes UX friction by hiding legitimate receipts from default search, while re-indexing (`IndexScreenshotWorker`) must never clobber manual user corrections.
- **Decision:**
  1. **Precision-Gated `SENSITIVE_INFO` Rules:** Trigger `SENSITIVE_INFO` (`threshold = 0.70f`) only on explicit credential/secret patterns (OTP codes + secret phrasing, Wi-Fi/account passwords/PINs/CVVs, seed/private keys, or unmasked PAN/Aadhaar/passport formats with explicit labels) rather than broad payment terms or masked account suffixes (`XXXX1234`).
  2. **Re-Indexing Lock Guard (`ScreenshotCategoryHelper`):** Before applying classifier predictions in `IndexScreenshotWorker` or `ClassifyBackfillWorker`, inspect `CollectionDao.findLockedCategoryIds(screenshotId)`. If user-locked overrides exist, preserve locked assignments verbatim and synchronize `screenshots.is_sensitive` + `screenshot_fts.collection_labels` from the locked set.
  3. **DAO Boundary Hygiene:** Keep collection, favorite, and cross-ref mutations on `CollectionDao` (20 methods) to keep `ScreenshotDao` (34 methods) strictly within Detekt's 35-method interface threshold without splitting DAOs prematurely.

---

## ADR-017: Lens `ContentScale.Fit` Coordinate Alignment & User-Confirmed Entity Actions
- **Status:** Accepted
- **Context:** Phase 7 requires exact bounding-box overlay rendering over arbitrarily aspect-ratioed screenshots inside zoomable/pannable containers, disambiguation between 10-digit IRCTC PNRs and Indian phone numbers, and strict consent rules before invoking external intents.
- **Decision:**
  1. **Fitted Image Rect Mapping (`LensCoordinateMapper`):** Compute the exact letterboxed image viewport rect inside `RecallLensOverlay` from `(containerWidth, containerHeight, imageWidth, imageHeight)` and place the tap gesture detector inside the zoomed/panned `graphicsLayer` child `Box` so overlay drawing and block hit-testing share one distortion-free transform.
  2. **Contextual Confidence & Disambiguation (`RegexContextualEntityExtractor`):** Known UPI PSP suffixes (`okicici`, `okaxis`, `ybl`, `paytm`, etc.) yield `HIGH` confidence while unknown handles receive `LOW` (`Suggested — check value`). 10-digit IRCTC PNRs are anchored to `PNR` cues and excluded from phone extraction unless explicit `Call`/`Mob`/`+91` context is present.
  3. **Consent-Gated Actions & Sensitive Clipboard Tagging:** External `DIAL`/`SENDTO`/`VIEW`/`SEND` intents require explicit confirmation in `ScreenshotDetailLensScreen`; clipboard copies from `isSensitive = true` screenshots set Android 13+ `android.content.extra.IS_SENSITIVE`.

---

## ADR-018: Dual Inexact AlarmManager + WorkManager Reminder Delivery, DB-Status Deduplication & Sensitive Notification Redaction
- **Status:** Accepted
- **Context:** Phase 8 introduces deadline-derived reminder suggestions (`ReminderSuggestionGenerator`), local notification delivery (`ReminderNotificationDisplayer`), reboot/timezone rescheduling (`BootAndTimezoneReceiver`), and Screen 11 (`RemindersScreen`). Google Play restricts `USE_EXACT_ALARM` (`ADR-010`), Android 13+ requires runtime `POST_NOTIFICATIONS` consent, sensitive screenshots (`is_sensitive = 1`) must never leak contents onto lock screens (`Rule 7`), and `@AndroidEntryPoint` BroadcastReceivers cannot invoke Hilt field injection inside pure Robolectric library unit tests without `@HiltAndroidApp`.
- **Decision:**
  1. **Dual Inexact Scheduling (`ReminderSchedulerImpl`):** Schedule user-confirmed reminders with `AlarmManager.setAndAllowWhileIdle` (promoting to `setExactAndAllowWhileIdle` only when `exactRequested && canScheduleExactAlarms()` on API 31+, never declaring `USE_EXACT_ALARM` or `SCHEDULE_EXACT_ALARM`) paired with a unique `WorkManager` `OneTimeWorkRequest` (`ReminderWorker`) fallback for Doze/OEM reliability.
  2. **Atomic DB-Status Deduplication (`ReminderNotificationDisplayer`):** Transition `ReminderEntity.status` from `SCHEDULED` to `FIRED` in Room before posting so AlarmManager and WorkManager cannot double-fire the same reminder.
  3. **Sensitive Notification & Suggestion Redaction:** Redact `suggestedTitle` for `isSensitive` screenshots at suggestion generation time, and replace notification title/body + lock-screen `publicVersion` (`VISIBILITY_PRIVATE`) whenever `isScreenshotSensitive(screenshotId)` is true.
  4. **Testable Receiver Dispatch Boundary:** Isolate broadcast filtering and background rescheduling into `BootAndTimezoneReceiver.handleIntent(...)` called by `onReceive(...)` after action validation, enabling pure Robolectric unit tests while preserving `@AndroidEntryPoint` injection in `:app`.

---

## ADR-019: Extractive Ask Recall Safety Gates, Block-Level Citation Routing & Anti-Merge Memory Clustering
- **Status:** Accepted
- **Context:** Phase 9 implements offline factual QA (`AskRecallEngineImpl`) without a generative LLM and automatic multi-screenshot activity bundling (`MemoryGraphEngine`, `MemoryGraphRepositoryImpl`). Extractive totals risk double-counting duplicate receipts or guessing between conflicting amounts, while naive category matching risks merging unrelated everyday payments or re-suggesting user-rejected bundles.
- **Decision:**
  1. **Deduplicated Summation & Conflict Safety Gates (`AskRecallAmountHelper`):** Multi-item totals (`AMOUNT_TOTAL`) deduplicate receipts by SHA-256 hash, overlapping normalized `TXN_ID`/`PNR` keys, and `(dayBucket, currency, amount, snippet)` keys, separating distinct currencies cleanly. Single-item lookups (`AMOUNT_SINGLE`) trigger `fallbackOnly = true` whenever top rival hits conflict closely or un-anchored amounts tie within one receipt.
  2. **Block-Level Bounding-Box Deep Linking (`RecallRoute.LensDetail.focusBlockId`):** Every extracted answer and fallback card attaches `QaEvidence(screenshotId, blockId, snippet, extractedValue)` backed by full-block Room hydration (`SearchDao.loadAllBlocksForScreenshots`), allowing `AskRecallScreen` citations to open `ScreenshotDetailLensScreen` with that exact OCR block highlighted.
  3. **Weighted Graph Anti-Merge & Persistent Pair Suppression (`MemoryGraphEngine`):** Edges require combined weight `>= 0.65` (so category similarity `+0.35` alone never merges two receipts), `is_sensitive = 1` screenshots are excluded from clustering, accepted clusters remain preserved across `recomputeClusters()`, and cluster rejections/member removals persist canonical pairs into `rejected_memory_pairs`.

---

## ADR-020: Zero-Mean 2D-DCT `pHash`, Receipt-Template Guardrails & Consent-Gated `MediaStore.createDeleteRequest`
- **Status:** Accepted
- **Context:** Phase 10A introduces `dHash` / `pHash` near-duplicate detection, clutter analysis, and `RecallCleanScreen`, while Phase 10B evaluates multimodal text-to-image search (`docs/PHASE10B_VISUAL_SEARCH_MEMO.md`). Naive perceptual hashing suffers from bit flips under brightness shifts/separable gradients and falsely groups distinct UPI/bank receipts sharing identical app layouts, while unprompted deletions violate Play Store scoped storage rules (`Rule 9`).
- **Decision:**
  1. **Zero-Mean 2D-DCT `pHash` (`PerceptualHashMath`):** Mean-center the `32×32` grayscale input before computing the low-frequency `8×8` DCT coefficients and median thresholding, paired with `9×8` gradient `dHash`, persisted into `screenshots.dhash` / `phash` during `IndexScreenshotWorker` and lazily backfilled via `DuplicateDao` + `DuplicateRepositoryImpl`.
  2. **Strict Receipt-Template Guardrail (`DuplicateFinder`):** Even when perceptual Hamming distances satisfy `dDist <= 6` and `pDist <= 6` with aspect ratio delta `<= 0.05`, pairs carrying distinct `TXN_ID`/`PNR`/`TRACKING_ID` values, distinct primary `AMOUNT` values, or divergent date stamps (`> 10 min`) are **excluded** from near-duplicate clustering.
  3. **Consent-Gated Deletion & OS Gallery Prompt:** `RecallCleanScreen` requires explicit confirmation before deleting from Recall's local index and uses `ActivityResultContracts.StartIntentSenderForResult` with `MediaStore.createDeleteRequest` on API 30+ whenever the user opts to delete `content://` originals from system Gallery.
  4. **Multimodal Separation (`Phase 10B`):** Defer dual-encoder text-to-image search (`MobileCLIP`/`SigLIP`, `+95–190 MB`) to v1.1+ Play Asset Delivery per [PHASE10B_VISUAL_SEARCH_MEMO.md](PHASE10B_VISUAL_SEARCH_MEMO.md) so v1.0 remains strictly offline under `< 60 MB` and never compares MiniLM text vectors with visual hashes.

---

## ADR-021: ProcessLifecycle Biometric App Lock, Dynamic `FLAG_SECURE` & Complete Cryptographic Index Wipe
- **Status:** Accepted
- **Context:** Phase 11 hardens Recall's security guarantees against recents-snapshot exposure (`FLAG_SECURE`), background lock bypass, PII log leakage, and incomplete data deletion (standalone `@Fts4`, reminder, duplicate, memory cluster, RAM vector index, DataStore, and Android Keystore keys not cascaded solely by `DELETE FROM screenshots`).
- **Decision:**
  1. **Process-Level Lock State (`AppLockManager` + `ProcessLifecycleOwner`):** Switching `MainActivity` to `FragmentActivity` enables Jetpack `BiometricPrompt` (`BIOMETRIC_STRONG | DEVICE_CREDENTIAL`). Cold start locks before any `HomeScreen` frame renders, `ProcessLifecycleOwner` tracks foreground/background grace periods (`0s`, `60s`, `300s`), and opaque `BiometricLockOverlay` replaces `RecallNavShell` whenever `isLocked == true`.
  2. **Dynamic `FLAG_SECURE` Protection:** `MainActivity` enables `WindowManager.LayoutParams.FLAG_SECURE` whenever `isLocked == true`, `biometricLockEnabled == true`, or navigating inside `SENSITIVE_INFO` / `PrivacySecurityScreen`, blocking OS recents thumbnails and screenshots on locked or sensitive screens.
  3. **Comprehensive Cryptographic & Table Wipe (`DuplicateDao.wipeAllTables()`):** `Delete All Recall Index Data` requires double confirmation on `PrivacySecurityScreen` and atomically clears all Room tables (including non-FK `@Fts4`, `reminders`, `reminder_suggestions`, `memory_clusters`, `rejected_memory_pairs`, `duplicate_groups`, `search_history`, custom `collections`), deletes app-private files, refreshes `InMemoryVectorIndex`, deletes `AndroidKeyStore` key `recall_vault_aes_key`, and clears DataStore preferences.
  4. **Expanded Redaction (`LogRedactor`):** Strips URIs, email/UPI handles, PAN identifiers, OTP/PIN/CVV tokens, currency amounts, phone/long IDs, and quoted text; release builds suppress debug logs and stacktraces cleanly.

---

## ADR-022: Unrolled Int8 Vector Scan, Zero-Lock Snapshot Caching & Honest Host vs Device Benchmarking
- **Status:** Accepted
- **Context:** Phase 12 requires optimizing startup and 10,000-screenshot retrieval performance alongside research-grade offline AI/ML evaluation (`ml-eval/` + `PERFORMANCE.md`). Because Android hardware/emulators (`ENV-001`) and local Python runtimes (`ENV-002`) are unavailable inside the automated build shell, results must strictly distinguish executed Kotlin JVM benchmarks from deferred hardware/Python runs.
- **Decision:**
  1. **Vector Scan Optimization (`VectorBlobCodec` + `InMemoryVectorIndex`):** Applied 4x loop unrolling in `dotProductNormalizedInt8` and cached a `@Volatile` contiguous `Array<VectorEntry>` snapshot rebuilt only on mutation, eliminating per-search lock overhead and list flattening allocations while preserving exact cosine results (`6.66 ms` P95 for 10,000 384-d vectors on JDK 21).
  2. **JNI NEON Deferred:** Keep pure Kotlin Int8 scan for v1.0 (no extra `.so` binary or 16 KB alignment risk); revisit JNI NEON only if future on-device Macrobenchmark exceeds 80 ms at 10,000 items.
  3. **ART Baseline Profile & Evaluation Suites:** Bundled `app/src/main/baseline-prof.txt`, fixed `.github/workflows/android-ci.yml` merged-manifest path (`merged_manifests/debug/processDebugManifest`), authored template-grouped zero-leakage Python evaluation in `ml-eval/`, and added executable Kotlin benchmarks (`ScaleAndEvaluationBenchmarkTest`).

---

## ADR-023: Phase 13 Accessibility Remediations, Dependency Audit & Release ProGuard Hardening
- **Status:** Accepted
- **Context:** Independent Phase 13 audit (`TESTING.md` §4) revealed four real hardening opportunities: a sub-`48.dp` thumbnail remove control on `ConnectedMemoriesScreen`, Canvas-only OCR rectangles on `RecallLensOverlay` without TalkBack action traversal, incomplete LiteRT/MiniLM license lines on Screen 17, and missing explicit `kotlinx.serialization` Navigation / `BiometricPrompt` rules in `app/proguard-rules.pro`.
- **Decision:**
  1. **TalkBack Canvas Action Exposure (`RecallLensOverlay`):** Exposed `SemanticsActions.CustomActions` (`"Select block: ..."`, up to 25 blocks) alongside explicit block-count content description so non-sighted TalkBack users can traverse and select OCR evidence blocks without visual touch coordinates.
  2. **Minimum Touch Target Compliance (`ConnectedMemoriesScreen`):** Wrapped the `22.dp` remove badge inside a `48.dp` `IconButton` and added `Role.Button` + explicit screenshot semantics.
  3. **Attribution & R8 Keep Rules:** Completed Screen 17 attributions (LiteRT `1.4.2`, `all-MiniLM-L6-v2` Apache 2.0, ML Kit v2) and added explicit R8 rules for `@kotlinx.serialization.Serializable` `com.recall.app.core.ui.navigation.**` routes and `BiometricPrompt$AuthenticationCallback`.
  4. **Inert Transitive Dependencies Verified:** `:app:dependencies --configuration releaseRuntimeClasspath` confirms zero network/analytics/telemetry/deprecated crypto libraries; ML Kit v2's internal `firebase-encoders`/`firebase-components`/`firebase-annotations` remain inert offline with zero `INTERNET` permission.

---

## ADR-024: Release Bundle Configuration, Non-Hardcoded Upload Signing & 16 KB ELF Verification
- **Status:** Accepted
- **Context:** Phase 14 prepares Recall (`versionCode = 1`, `versionName = "1.0.0"`) for Play Console submission (`PLAY_STORE.md` & `ROADMAP.md`), requiring Play App Signing support without committed secrets, < 60 MB per-device Play downloads, 16 KB page-size `.so` compliance, and complete offline license attribution.
- **Decision:**
  1. **Configuration-Cache-Safe Upload Signing:** `app/build.gradle.kts` reads Play upload keystore coordinates via Gradle `providers.environmentVariable("RECALL_RELEASE_*")` or a gitignored `keystore.properties` template (`keystore.properties.example`), falling back safely to unsigned release builds when credentials are absent.
  2. **AAB Splits & 16 KB Uncompressed Packaging:** Enabled `bundle { abi { enableSplit = true }; density { enableSplit = true }; language { enableSplit = false } }` and `packaging { jniLibs { useLegacyPackaging = false } }`. Verified all 8 64-bit ELF64 `.so` binaries (`arm64-v8a` & `x86_64`) inside `app-release.aab` (`52.95 MB` total / `~30.48 MB` `arm64-v8a` compressed payload) have `PT_LOAD p_align = 0x4000`.
  3. **Offline Complete License Asset:** Derived resolved runtime Maven coordinates from `:app:dependencies --configuration releaseRuntimeClasspath` into `app/src/main/assets/open_source_licenses.txt` (loaded off `Dispatchers.Main` in Screen 17) and documented them alongside bundled model terms in `THIRD_PARTY_LICENSES.md` and `docs/PRIVACY_POLICY.md`.

---

## ADR-025: Automatic MediaStore Photo & Screenshot Discovery (Supersedes `ADR-002` v1.0 Restriction)
- **Status:** Accepted (Product Owner Directive)
- **Supersedes:** Strict `"omit READ_MEDIA_IMAGES in v1.0"` clause of `ADR-002`.
- **Context:** Live hardware testing demonstrated that manual-only Photo Picker import creates prohibitive friction for the core product promise (*"Capture anything. Find everything."*). The product owner directed that Recall must automatically discover and index device images (`ALL_PHOTOS` by default across Camera, Screenshots, Downloads, and Messaging folders, with an optional `SCREENSHOTS_ONLY` filter).
- **Decision:**
  1. **Manifest Permissions:** Declare `READ_MEDIA_IMAGES` (API 33+), `READ_MEDIA_VISUAL_USER_SELECTED` (API 34+ partial access), and `READ_EXTERNAL_STORAGE` (`maxSdkVersion = 32`), while retaining strict offline removal of `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_EXACT_ALARM`.
  2. **Incremental Zero-Duplication MediaStore Pipeline:** `MediaAutoSyncManagerImpl` queries `MediaStore.Images.Media.EXTERNAL_CONTENT_URI` sorted by `DATE_ADDED DESC`, filters via pure `MediaStorePhotoFilter`, deduplicates known `source_uri` entries in `< 5 ms` via `DuplicateDao.findKnownSourceUris()`, stages up to `250` unindexed photos per batch without copying files onto `filesDir`, and triggers `AutoSyncScreenshotsWorker` via both debounced `ContentObserver` and WorkManager `ContentUriTrigger`.
  3. **User Choice & Play Compliance Disclosure:** Onboarding (`PermissionPrivacyScreen`), Home, Ingestion, and Settings preserve manual Photo Picker + Share Intent fallback when storage permission is declined. Because `READ_MEDIA_IMAGES` triggers Google Play's **Photo & Video Permissions Declaration**, Play submission requires justifying core visual-memory indexing (and reviewer approval is not automatic).

---

## ADR-026: Full Power Pack — On-Device Visual AI, QR/Barcode Lens, Typo/Filtered Search, Spend Insights, AES-GCM Vault & Home Widget
- **Status:** Accepted
- **Refines / Extends:** `ADR-007` (adds bundled ML Kit visual tagging + dominant color search + pixel-palette similarity without cloud models or heavy MobileCLIP weights) and `ADR-009` (adds app-private AES-256-GCM encrypted file vault with opt-in gallery original deletion).
- **Context:** While OCR + MiniLM handles text-heavy screenshots cleanly, users capturing physical objects, product photos, QR/UPI receipts, Wi-Fi codes, and multi-month spending need textless visual retrieval, barcode/Wi-Fi/QR entity extraction, typo-resilient search & filtering, financial spend insights, multi-select cleanup, encrypted vault storage, and one-tap home-screen widget entry—strictly within zero `INTERNET` and `< 60 MB` single-ABI Play budgets.
- **Decision:**
  1. **Offline Visual AI & QR/Barcode (`:core:ai`, `:core:media`):** Added bundled `com.google.mlkit:image-labeling:17.0.9` + `barcode-scanning:17.3.0` + pure-Kotlin `DominantColorAnalyzer` (sampled RGB->HSV quantized palette + 64-bit `color_signature`), storing `visual_tags`, `dominant_colors`, `color_signature` in Room v2 (`MIGRATION_1_2`) and indexing visual tokens into `screenshot_fts.visual_tokens` + `chunk_index = -2` MiniLM visual vectors so zero-text photos remain discoverable.
  2. **Filtered, Sorted & Typo-Resilient Search + Spend Insights (`:core:retrieval`, `:feature:search`, `:feature:ask`):** Added bounded Damerau-Levenshtein typo tolerance in `LexicalScorer` & `SearchRepositoryImpl`, `SearchMediaFilter` (`ALL`, `HAS_QR_BARCODE`, `VAULTED_ONLY`, `VISUAL_NO_TEXT`, `FAVORITES_ONLY`), `SearchSortOrder` (`RELEVANCE`, `NEWEST`, `OLDEST`, `AMOUNT_DESC`), `VisualSimilarityScorer` (shared tags + `color_signature` + `pHash`), and deterministic `SpendAnalyticsEngine` powering `Ask Recall`'s offline `SpendAnalyticsCard` (`30d`/`90d`/`365d`, multi-currency totals, category chips, monthly trends).
  3. **AES-256-GCM Private Vault, Batch UX & Home Widget (`:core:media`, `:core:ui`, `:feature:home`, `:feature:lens`, `:app`):** `VaultAndBatchRepositoryImpl` encrypts selected originals via Android Keystore `AesGcmPayloadCodec` (`vault/<id>.enc`), removes originals only through system `MediaStore.createDeleteRequest` consent, decrypts strictly into RAM-backed `ByteArray` inside Recall Lens, adds Home multi-select (`Star`/`Sensitive`/`Remove`), and adds `RecallSearchWidgetProvider` deep-linking into `Search` or `Ask`.
- **Consequences:** Single-ABI `arm64-v8a` compressed AAB payload rose modestly from `~30.48 MB` to `~39.13 MB` (`< 60 MB` budget), and all 12 64-bit native `.so` files (including `libbarhopper_v3.so` & `libmlkitcommonpipeline.so`) remain 16 KB ELF (`0x4000`) compliant.

---

## ADR-027: v1.2.0 Production Scaling — 4-Band LSH Duplicate Finder, MediaStore Reconciliation & Bounded AI Worker Concurrency
- **Status:** Accepted
- **Context:** Real-device profiling on **OPPO CPH2737** (`arm64-v8a`, SDK 36) surfaced three production scaling bottlenecks for large personal photo libraries: (1) quadratic $O(N^2)$ pairwise near-duplicate matching in `DuplicateFinder`, (2) externally deleted gallery photos remaining marked `AVAILABLE` until individually opened, and (3) unbounded parallel WorkManager `IndexScreenshotWorker` executions spawning simultaneous 2560px JPEG decodes & ML Kit pipelines (`1.68 GB` `Native Heap` spike + MediaTek `JpegOal` timeouts).
- **Decision:**
  1. **4-Band Multi-Probe LSH Duplicate Engine & Recall Clean UX (`:core:retrieval`, `:feature:clean`):** Replaced $O(N^2)$ scan with 8-band 16-bit LSH bucketing (`LshCandidateMatcher` over `pHash` + `dHash`), EXIF-aware bitmap decode fallback via `ImageDecoder` / thumbnails, `STRICT` / `BALANCED` / `BROAD` DataStore sensitivity tiers, OCR/palette corroboration for WhatsApp/compressed copies, numeric/OTP/order-ID/UPI conflict guardrails, side-by-side comparison modal, one-tap `Select All Extras`, selection savings badge, and dismissed group restore.
  2. **Full-Scan MediaStore Deletion Reconciliation & Coil 3 Cache Bounds (`:core:media`, `:app`):** `MediaAutoSyncManagerImpl.syncNow()` reconciles `MEDIASTORE` rows against live gallery URIs strictly after a full cursor completion (`MEDIA_UNAVAILABLE` / restored `AVAILABLE`), and `RecallApplication` implements `SingletonImageLoader.Factory` (`20%` RAM cache + `64 MB` offline disk cache).
  3. **Bounded Indexing Memory & Play Polish (`:core:media`, `:app`, `:feature:settings`):** Added a process-wide `Semaphore(1)` around `IndexScreenshotWorker` decode + Vision/OCR stages, reduced `MAX_OCR_EDGE_PX` to `1920`, capped WorkManager thread pool to `2` in `RecallApplication`, bumped `versionCode = 2` / `versionName = "1.2.0"`, added ProGuard AI keeps, and added `Library & Index Diagnostics` (`Sync Media Now` + `Trim Cache`) in Settings.
- **Consequences:** Physical `OPPO CPH2737` `Native Heap` dropped by `5.7x` during ingestion (`1,687,956 KB` -> `291,992 KB`) with zero `JpegOal` codec errors, cold start measured `756 ms`, `107/107` unit tests & `5/5` physical device tests passed, and `arm64-v8a` compressed AAB size remains `~39.75 MB`.

---

## ADR-028: v1.3.0 Intelligence Upgrade — Ask Recall v2, Visual Connected Memories, Lens Markdown Notes & Search Time Windows
- **Status:** Accepted
- **Context:** After shipping the `v1.2.0` production scaling baseline (`ADR-027`), everyday user workflows exposed four high-value opportunities for a richer personal visual memory assistant—all achievable completely offline using Recall's existing SQLite/MiniLM/ML Kit signals without increasing model count or network footprint: (1) multi-item QA digests and formatted Wi-Fi credential extraction (`Ask Recall`), (2) grouping zero-text photo bursts/scenes (`Connected Memories`) using existing visual object tags and HSV palette signatures, (3) structured offline knowledge export from screenshots (`Recall Lens`), and (4) temporal window filtering (`Last 7 Days` / `Last 30 Days`) plus always-reachable Home library sync.
- **Decision:**
  1. **Ask Recall v2 (`:core:retrieval`, `:feature:ask`):** Extended `QaIntentClassifier` with `isListQuery` multi-item intent detection, `HAS_QR_BARCODE` filtering, broadened expense totals, and routing for `WIFI_CONFIG`, `QR_CODE`, and `BARCODE`. Extended `AskRecallEngineImpl` with multi-screenshot bulleted digests (`collectMatchingEntities` / `buildIdentifierListResponse`) and structured `WIFI:S:...;P:...` formatting (`formatEntityAnswer`), plus one-tap answer copy (`SnackbarHost`) and new starter chips in `AskRecallScreen`.
  2. **Connected Memories v2 (`:core:retrieval`):** Extended `MemoryGraphEngine` (`MemoryGraphRepositoryImpl` + `VaultAndBatchDao`) with `UPI_ID` / `QR_CODE` / `BARCODE` identifier matching and a `24h` `VISUAL_STORY_WEIGHT = 0.68f` affinity rule triggered when `DominantColorAnalyzer.signatureSimilarity >= 0.85` or `>= 2` shared ML Kit `visualTags`, generating `"<VisualTag> Moments"` `ClusterType.VISUAL_STORY` clusters even for textless photos.
  3. **Recall Lens Markdown Note Digest (`:feature:lens`):** Added pure offline `LensNoteDigestFormatter.toMarkdown(...)` plus `Copy Note (.md)` and `Share Note` actions inside `ScreenshotDetailLensScreen` (`DetailsTabContent`).
  4. **Search Time Windows, Home Quick Actions & `v1.3.0` Packaging (`:feature:search`, `:feature:home`, `:app`):** Added `SearchTimeWindow` (`ALL_TIME`, `LAST_7_DAYS`, `LAST_30_DAYS`) wiring `dateFromMs` into `SearchQuery` with `7 Days` / `30 Days` filter chips, made the Home top-bar `Sync` action always available (opening active indexing or running `refreshAccessAndSyncIfAllowed(showFeedback = true)`), surfaced vaulted item state in `HomeUiState`, and bumped `versionCode = 3` / `versionName = "1.3.0"`.
- **Consequences:** Zero new native binaries, zero new permissions (`INTERNET`/`ACCESS_NETWORK_STATE`/`USE_EXACT_ALARM` remain absent), `110` unit & Robolectric tests across `46` suites + `5/5` physical `OPPO CPH2737` instrumentation tests pass (`0` failures), R8 cold start measured `608 ms` (`TOTAL PSS: 128,462 KB`), and `app-release.aab` measures `82.39 MB` (`45.07 MB` across `arm64-v8a` + base bundle entries excl. non-arm64 ABIs).

---

## ADR-029: v1.4.0 Flagship Interactive UI/UX & Visualization Upgrade — Command Center, Constellation Graph, Multi-Turn Ask & Lens Ribbon
- **Status:** Accepted
- **Context:** Recall `v1.3.0` (`ADR-028`) delivered deep on-device intelligence (ML Kit OCR + Labeling + QR/Barcode, MiniLM vectors, hybrid search, AES-GCM vault, extractive QA, visual memory clusters, and LSH cleanup), while opportunities remained to elevate the UI/UX into a distinctive, interactive, consumer-flagship visual memory experience without bloating binary size, battery, or accessibility.
- **Decision:**
  1. **Design System Motion, Micro-Interactions & Navigation (`:core:ui`, `:app`):** Upgraded `RecallSearchPill` with animated prompt marquee cycling & `"AI"` pill badge; added spring press scaling, bottom contrast scrims, and long-press haptic feedback to `ScreenshotGridCard`; added reusable Canvas `MemoryCoverageRing` and `PulseDotIndicator` components honoring `LocalReducedMotion`; refined `RecallBottomBar` & `RecallNavigationRail` with hairline dividers and animated icon springs; added rounded, pulsing active-block highlights & double-tap zoom spring/haptics to `RecallLensOverlay`; and added smooth `RecallNavHost` screen transitions gated cleanly behind `!LocalReducedMotion`.
  2. **Home Memory Command Center (`:feature:home`):** Injected `CollectionDao` and `TimeProvider` into `HomeViewModel` and redesigned `HomeScreen` with `MemoryCommandHeroCard` (live Canvas AI coverage ring + on-device status pulse + indexed/7-day/vaulted stats), 4-tile `QuickIntelligenceRow` (`Ask AI`, `Memories`, `Remind`, `Clean`), scrollable `CollectionsSpotlightStrip`, and an interactive `RecentCapturesSection` (`All` / `Starred` / `7 Days` filters + `Rail` / `3-Column Grid` toggle).
  3. **Interactive Connected Memories Constellation (`:feature:memories`):** Added `MemoryConstellationCanvas.kt` (`ConstellationLayoutEngine` golden-angle radial positioning, pinch/pan/tap gestures, dashed/solid strength-weighted edges, animated hub aura, and `SelectedConstellationInspector`) paired with cluster-type filter chips and a `Constellation / Cards` view toggle on `ConnectedMemoriesScreen`.
  4. **Multi-Turn Ask Recall & Canvas Spend Bar (`:feature:ask`):** Upgraded `AskRecallViewModel` with `conversationHistory: List<QaTurnUi>` + `clearThread()`, and upgraded `AskRecallScreen` with a full multi-turn citation thread view, thinking status banner, and an animated Canvas `SpendBreakdownCanvasBar` chart + category share legend inside `SpendAnalyticsCard`.
  5. **Recall Lens Quick-Action Ribbon & Color Swatches (`:feature:lens`):** Added an interactive `EntityQuickActionsRibbon` above the Lens sheet and true color swatch chips inside `DetailsTabContent`, plus bumped `versionCode = 4` / `versionName = "1.4.0"`.
- **Consequences:** All `112` unit & Robolectric Compose UI tests across `47` suites + `5/5` physical `OPPO CPH2737` instrumentation tests pass (`0` failures), `ktlintCheck` + `detekt` + `lintDebug` are clean, `app-release.aab` measures `82.53 MB` (`45.20 MB` `arm64-v8a`-filtered bundle entries incl. metadata) with zero forbidden permissions, and signed R8 cold start on `OPPO CPH2737` measured `729 ms` (`TOTAL PSS: 148,213 KB`).

---

## ADR-030: v1.4.1 Large-Library Crash Fix — Scalar Aggregates, Slim Room Projections & Paged Embeddings (`CursorWindow` Overflow Guardrails)
- **Status:** Accepted
- **Context:** Real-device testing on `OPPO CPH2737` (`v1.4.0`, `versionCode = 4`) once the personal gallery exceeded ~980 queued/indexed photos revealed a fatal crash on startup: `IllegalStateException: Couldn't read row 979, col 0 from CursorWindow` inside `ScreenshotDao_Impl.observeIncompleteJobs$lambda$0` (retraced via R8 `mapping.txt`). Android's SQLite `CursorWindow` enforces a strict `2 MB` per-cursor memory cap; unbounded `SELECT * FROM screenshots` queries in `ScreenshotDao.observeIncompleteJobs()` and `ScreenshotDao.observeAll()` transferred wide columns (`color_signature` BLOB, URIs, paths, tags) that overflowed `2 MB` around row 950–980.
- **Decision:**
  1. **Scalar Metrics & Slim Projections (`VaultAndBatchDao`, `HomeViewModel`, `ScreenshotRepositoryImpl`):** Added `HomeMetricsRow` (1-row SQL aggregate for `totalCount`, `readyCount`, `vaultedCount`, `favoritesCount`, `recentCount`), `observeIncompleteJobsCount()`, `IncompleteJobRow` (`LIMIT 200`), `observeRecentSummaryRows` (`LIMIT 18` via `flatMapLatest`), and `observeAllSummaryRows` (`LIMIT 400`, omitting `color_signature` BLOBs & long internal paths). `HomeViewModel` now consumes **< 8 KB** per SQLite emission regardless of total photo count.
  2. **DAO Limits & Paged Vector Warmup (`ScreenshotDao`, `CollectionDao`, `SearchDao`, `DuplicateDao`, `InMemoryVectorIndex`):** Bounded `observeIncompleteJobs()` (`LIMIT 200`), `observeAll()` (`LIMIT 400`), `CollectionDao` list queries (`LIMIT 400`), `DuplicateDao` cleanup queries (`LIMIT 2000`), and replaced unbounded `loadAllIndexedEmbeddings()` calls in `InMemoryVectorIndex` and `MemoryGraphRepositoryImpl` with keyset/offset paging `loadIndexedEmbeddingsPage(limit = 1000, offset)` so `10,000+` embeddings load reliably without exceeding `2 MB` per cursor.
  3. **3,000-Row Physical Device Regression Test & Version Bump (`ScreenshotDaoTest`, `:app`):** Added `largeQueuedAndIndexedLibraryDoesNotOverflowCursorWindow()` (1,500 queued + 1,500 indexed rows with 64-byte `color_signature` BLOBs & 220-char URIs) executed on `OPPO CPH2737`, and bumped `versionCode = 5`, `versionName = "1.4.1"`.
- **Consequences:** Installing `v1.4.1` directly over the user's live `OPPO CPH2737` database (preserving all queued/indexed photos) launched cleanly with **`0` `CursorWindow` allocation errors** and **`0` crashes** in `logcat -b crash`, while `6/6` instrumentation tests (`ScreenshotDaoTest` `4/4`) and `112/112` JVM/UI unit tests passed.

---

## ADR-031: Recall 2.0 Persistent Memory Core — Unified Memory Abstraction, Versioned Binary Vector Engine, Mutex-Hardened LiteRT & 9-Stage Durable Ingestion
- **Status:** Accepted
- **Context:** Phase 15 Baseline Audit (`AUD-201` through `AUD-213`) identified four foundational blockers for Recall 2.0: (1) `InMemoryVectorIndex` rebuilt its vector snapshot from scratch on startup and every mutation in RAM without durable generation snapshots, rollback, or model-namespace isolation; (2) `LiteRtTextEmbedder` shared an unsynchronized `Interpreter` across `@InferenceDispatcher` parallelism 2 (`AUD-201`); (3) `IndexScreenshotWorker` and `PostOcrPipelineCoordinator` lacked explicit per-stage durability, pause/resume gates, thermal backpressure, and triggered full $O(N^2)$ `memoryGraphRepository.recomputeClusters()` on every imported image; and (4) `RecallApplication.onCreate()` fired 7 background sweeps before the first UI frame.
- **Decision:**
  1. **Unified Backward-Compatible Domain Model (`:core:model`, `UnifiedMemoryModels.kt`, `MIGRATION_2_3`):** Introduced `MemoryType` (`SCREENSHOT`, `PHOTO`, `PDF`, `SCANNED_DOCUMENT`, `TEXT_NOTE`, `URL_BOOKMARK`, `STRUCTURED_RECORD`, `AUDIO_TRANSCRIPT`, `VIDEO_TRANSCRIPT`), 9-stage `IngestionStage` (`DISCOVERED -> GRAPH_UPDATED`), `MemoryPermissionState`, `ModelProvenance`, `MemoryArtifactProvenance`, and `MemoryItem`. Extended `ScreenshotEntity` additively (`memory_type`, `pipeline_stage`, `operation_id`, `retry_count`, `stage_updated_at_ms`) in Room `version = 3` via non-destructive `MIGRATION_2_3` (backfilling existing `INDEXED` rows to `GRAPH_UPDATED`).
  2. **Checksummed Generation-Versioned Binary Vector Engine (`:core:retrieval`, `PersistentQuantizedVectorEngine`, `VectorIndexUpdater`):** Implemented pluggable `VectorIndexEngine` storing Int8 vectors in `CRC32`-verified `RCV2` `vectors.bin` generation directories with append-only `delta_<gen>.bin`, persisted `tombstones_<gen>.txt`, atomic `CURRENT`/`PREVIOUS` pointer swaps, automatic corruption rollback, deterministic Room oracle fallback rebuild, and isolated `ModelProvenance.spaceKey` namespaces. Benchmarked quantized exact scan vs pure-Kotlin `HnswVectorEvaluator` at 1,000 vectors (`VectorIndexEngineTest`: exact build `23.46 ms` vs HNSW `1,274.76 ms`, HNSW `Recall@10 = 0.985`); retained checksummed flat quantized scan as the v2.0 Phase 16 default engine because compact sequential `Int8` arrays build ~54x faster (`< 24 ms` vs `1.27 s`) and preserve exact 1.0 oracle accuracy with < 4 MB per 10k items, keeping `HnswVectorEvaluator` ready for 50k–100k partitioning in Phase 28.
  3. **Mutex-Hardened LiteRT (`:core:ai`, `LiteRtTextEmbedder`) & Durable 9-Stage Pipeline (`:core:media`):** Serialized `Interpreter.runForMultipleInputsOutputs` with a Kotlin coroutine `Mutex` and pre-allocated direct buffers (`LoadedRuntime`); introduced `IngestionStageTracker` (pause/resume via `UserPreferencesRepository.indexingPaused`, `THERMAL_STATUS_SEVERE` yielding, stale claim recovery), debounced `PostOcrPipelineCoordinator` graph recomputation (`2,500 ms` trailing window), `RetrievalVectorIndexUpdater` incremental index publication/deletion, and `STARTUP_SWEEP_DELAY_MS = 2,200L` deferral in `RecallApplication.onCreate()`.
- **Consequences:** `124` unit & Robolectric tests across `60` suites + `9/9` physical `OPPO CPH2737` instrumentation tests (`:core:database` `6/6` incl. `MIGRATION_1_2` -> `MIGRATION_2_3` and standalone `MIGRATION_2_3`; `:core:ai` `2/2` incl. 8-way concurrent LiteRT stress test; `:core:retrieval` `1/1`) pass with `0` failures; zero network or exact-alarm permissions; `ktlintCheck` + `detekt` + `lintDebug` + R8 `:app:bundleRelease` (`86,577,670` bytes) green.

---

## ADR-032: Recall 2.0 Vision — Audited Optional Dual-Encoder Namespace, Visual Attribute Search & Layout-Aware Unicode-Safe Chunking
- **Status:** Accepted
- **Context:** Phase 17 requires genuine multimodal visual semantic search (`text <-> image` in a shared vector space strictly isolated from MiniLM OCR embeddings), visual reasoning & attribute matching (`"black background and red warning"`, `"blue shirt"`, `"mountains and lake"`, *"related pages of the same document"*), and layout-aware document processing (`RECEIPT_INVOICE`, `TICKET_BOARDING_PASS`, `ACADEMIC_DOCUMENT`, `EXAM_NOTICE`, `PRODUCT_INFO`, `CONVERSATION`, `STRUCTURED_TABLE`) with Unicode-safe overlap & page-level provenance—while respecting `AGENTS.md` core AAB size (`< 60 MB` ARM64 download target), zero network permissions, and strict commercial model licensing (`RSK-203`).
- **Decision:**
  1. **Commercially Audited Optional Vision Provider (`:core:model`, `:core:ai`, `ml-eval/`):** Defined `MultimodalModelManifest`, `ModelLicenseStatus`, `ModelLicenseRegistry` (allowing `Apache-2.0`/`MIT`/`BSD` and blocking `Apple-AML`/`CC-BY-NC`/unverified weights unless SHA-256 + license clear), `VisionEmbeddingProvider`, and `LiteRtClipDualEncoder` loading optional dual-encoder `.tflite` weights only from app-private `filesDir/models/vision/`. Core `.aab` remains lean (`86,605,249` bytes total) without 100–165 MB vision weights bundled by default. Authored `ml-eval/multimodal_benchmark.py` and `test_multimodal.py` verifying RGB preprocessing parity (`(c/255 - 0.5)/0.5`) and INT8 cosine fidelity against FP32.
  2. **Strict Namespace Isolation & Multimodal RRF Fusion (`:core:retrieval`):** Added `visualSemanticScore` + `WEIGHT_VISUAL_SEMANTIC = 0.90` RRF branch to `HybridRanker`, `runVisualSemanticBranch` in `SearchRepositoryImpl` (querying only the dedicated `visionProvenance` vector space in `VectorIndexEngine`, never dot-producting against MiniLM vectors), `DominantColorAnalyzer` perimeter background polarity (`Black` / `White`) + `QueryParser.visualAttributeTerms` matching, and `VisualSimilarityScorer.scoreDocumentPageContinuity` for multi-page document affinity.
  3. **Layout-Aware Document Analyzer & Unicode-Safe Chunking (`DocumentLayoutAnalyzer`, `TextChunker`, Room `v4`):** Implemented deterministic band reading-order restoration, 7-class `DocumentLayoutType` classification, `BlockRegionRole` tagging, provenance-bound `DocumentFieldPair` extraction, `BreakIterator`-aligned grapheme/surrogate/Indic-cluster-safe `TextChunker`, and non-destructive `MIGRATION_3_4` (`layout_type` on `ocr_documents`; `page_number`, `reading_order`, `region_role` on `ocr_blocks`).
- **Consequences:** `133` unit & Robolectric tests across `62` suites + `10/10` physical `OPPO CPH2737` instrumentation tests (`:core:database` `7/7` incl. `v1->v4` and standalone `MIGRATION_3_4`; `:core:ai` `2/2`; `:core:retrieval` `1/1`) pass (`0` failures); Python `ml-eval` script and physical CLIP-weight inference remain cleanly gated by `ENV-002` (Python absent on host) and optional model-pack provisioning.

---

## ADR-033: Recall 2.0 Multilingual Intelligence — Mixed-Script Routing, Cross-Script Transliteration Bridge & Indian Contextual Normalization
- **Status:** Accepted
- **Context:** Phase 18 requires strong multilingual retrieval and deterministic normalization for Indian users across English, Hindi (Devanagari + Romanized Hinglish), and Bengali (Bengali script + Romanized Banglish)—covering regional numerals, lakh/crore/hazaar amounts, regional months, ambiguous `dd/MM/yyyy` vs `MM/dd/yyyy` dates, and Unicode-combining-mark BM25/query tokenization without losing original `rawValue` fidelity or violating `< 60 MB` core `.aab` budget (`RSK-203`) / ML Kit script limits (`ADR-005`).
- **Decision:**
  1. **Script Detection & Honest Extensible OCR Router (`OcrScript`, `ScriptOcrRouter`, `MlKitOcrEngine`):** Extended `OcrScript` (`LATIN`, `DEVANAGARI`, `BENGALI`, `OTHER_UNSUPPORTED`), added per-block `IndianMultilingualNormalizer.detectScripts` mixed-script tagging and `OptionalScriptRecognizer` SPI + `NoOpBengaliOcrFallback`, explicitly stating ML Kit v2 handles Latin + Devanagari pixels natively while raw Bengali pixel OCR requires an optional Apache-2.0 pack (never faking unsupported bitmap OCR).
  2. **Zero-Weight Offline Cross-Script Bridge + Tokenization Fix (`MultilingualTranslationTable`, `IndianMultilingualNormalizer`, `QueryParser`, `LexicalScorer`, `IndexScreenshotWorker`):** Fixed Unicode combining mark (`\p{M}`, Devanagari/Bengali vowel matras & virama) word fragmentation in `QueryParser` and `LexicalScorer`; normalized Devanagari (`०-९`) & Bengali (`০-৯`) numerals; implemented bidirectional Devanagari/Bengali-to-Roman phonetic transliteration and domain concept expansion (`exam` <-> `परीक्षा`/`পরীক্ষা`/`pariksha`, `receipt` <-> `रसीद`/`রসিদ`/`rasid`, `500 taka` <-> `500 টাকা`); and registered commercial `Apache-2.0`/`MIT` multilingual embedding candidates in `ModelLicenseRegistry` + `ml-eval/multilingual_benchmark.py`.
  3. **Indian Contextual Normalization Preserving `rawValue` (`RegexContextualEntityExtractor`, `QueryParser`):** Added Indian lakh/crore/hazaar multiplier parsing (`1.5 lakh`, `2.5 crore`, `५०० रुपये`, `৫০০ টাকা`), Hindi/Bengali PNR/UTR/TXN prefixes, Devanagari/Bengali month parsing (`१५ दिसंबर २०२६`, `১৫ ডিসেম্বর ২০২৬`), and explicit slash-date disambiguation (`ConfidenceLevel.HIGH` when day or month > 12 vs `ConfidenceLevel.MEDIUM` for ambiguous `05/06/2026`), slicing original unmodified substrings into `rawValue`.
- **Consequences:** `140` unit & Robolectric tests across `64` suites + `10/10` physical `OPPO CPH2737` instrumentation tests pass (`0` failures); `app-release.aab` = `86,615,868` bytes (`+10.6 KB`); `0` forbidden network/alarm permissions; `ml-eval/multilingual_benchmark.py` remains `Blocked (ENV-002)` awaiting host Python setup.

---

## ADR-034: Recall 2.0 Local RAG — Bounded Modular Pipeline, Prompt-Injection Sanitizer & 3-Tier LocalGenerationProvider
- **Status:** Accepted
- **Context:** Phase 19 transforms Ask Recall from single-pass intent classification into a multi-turn conversational reasoning engine capable of coreference resolution, multi-document comparison, latest-value temporal resolution, and evidence-backed summarization while defending against OCR-embedded prompt-injection (`RSK-206`), privacy leakage during lock transitions, fabricated arithmetic, and `.aab` size bloat (`RSK-203`).
- **Decision:**
  1. **Modular Bounded Agentic State Machine (`:core:model`, `:core:retrieval`):** Defined explicit `RagModels.kt` contracts (`RagCapabilityTier`, `ConversationContextResolver`, `QueryDecomposer`, `CitationValidator`, `LocalGenerationProvider`) and implemented `DefaultConversationContextResolver`, `DefaultQueryDecomposer`, `BoundedEvidenceRetriever` (`maxIterations = 2`, `maxSubqueries = 3`, `candidateBudget = 12`, `deadlineMs = 1500L` via `withTimeoutOrNull`), and `RagMultiDocSynthesizer` (using `BigDecimal` accumulation and subtraction in `AskRecallAmountHelper` and comparison lines, plus `contentDateMs`-first latest-value supersession `EvidenceConflict` records).
  2. **Untrusted-Data Boundary & Verified Citations (`PromptInjectionSanitizer`, `DefaultCitationValidator`):** Sanitized every hydrated OCR block prior to synthesis, stripping instruction overrides, role-token hijacking, vault-exfiltration commands, and action execution directives while keeping valid financial/booking entities intact; stripped any claim lacking authorized screenshot citations and forced explicit abstention if zero claims validate.
  3. **3-Tier Capability Provider & Lock-State Clearance (`TieredLocalGenerationProvider`, `:feature:ask`):** Kept `ESSENTIAL` deterministic extraction and `ENHANCED` structured multi-doc synthesis 100% bundled offline without extra assets (`app-release.aab = 86,674,078` bytes), gating `ADVANCED` local model packs strictly behind commercial SPDX verification in `filesDir/models/rag/`. Observed `AppLockManager.isLocked` in `AskRecallViewModel` to cancel in-flight jobs and wipe conversation history/responses immediately on lock.
- **Consequences:** `153` unit & Robolectric tests across `66` suites (`0` failures, `0` skipped) + `10/10` physical `OPPO CPH2737` instrumentation tests pass cleanly (`ktlintCheck`, `detekt`, `lintDebug`, `bundleRelease` green; zero forbidden network/alarm permissions). Offline Python benchmark `ml-eval/rag_benchmark.py` remains `Blocked (ENV-002)` awaiting host Python.
