# System Architecture — Recall

> **Parent Spec:** [RECALL_MASTER_SPECIFICATION.md](RECALL_MASTER_SPECIFICATION.md)  
> **ADRs:** [DECISIONS.md](DECISIONS.md) | **Schema:** [DATABASE_SCHEMA.md](DATABASE_SCHEMA.md)

---

## 1. Architectural Principles

1. **Clean Architecture + MVVM + UDF (Unidirectional Data Flow):**
   - **UI Layer (`:feature:*`, `:core:ui`):** Jetpack Compose screens observing immutable `StateFlow<UiState>` from Hilt `@HiltViewModel`s; one-shot events via `Channel`/`SharedFlow` or state flags.
   - **Domain Layer (`:core:model`, domain use cases):** Pure Kotlin business rules and interfaces; zero Android framework dependencies where practical (enabling fast JVM unit tests).
   - **Data Layer (`:core:database`, `:core:datastore`, `:core:ai`, `:core:retrieval`, `:core:media`, `:core:security`, `:core:notifications`):** Repository implementations, Room DAOs, ML Kit/LiteRT wrappers, WorkManager workers.
2. **Strict Dependency Direction:** `:app` -> `:feature:*` -> `:core:*` -> `:core:model` / `:core:common`. Feature modules **never** depend on other `:feature:*` modules; cross-feature navigation goes through typed routes in `:app`.
3. **Single Source of Truth:** Room SQLite (`RecallDatabase`) owns all screenshot metadata, OCR text, FTS4 index, extracted entities, embeddings, collections, reminders, and memory edges (`ADR-003`).

---

## 2. Gradle Module Boundaries

| Module | Responsibility | Key Dependencies |
| :--- | :--- | :--- |
| `:app` | `Application` (Hilt + WorkManager config), `MainActivity` (Edge-to-edge, Biometric lock overlay, Share Intent trampoline), top-level NavHost | All `:feature:*`, `:core:*` |
| `:core:model` | Domain models (`Screenshot`, `OcrResult`, `ExtractedEntity`, `SmartCollection`, `Reminder`, `MemoryCluster`, `SearchQuery`, `SearchResult`, `QaAnswer`) | Kotlin stdlib only |
| `:core:common` | `AppDispatchers`, `TimeProvider`, `AppResult<T>`, `RecallLogger` (with PII redaction), string/currency/date formatters | Coroutines |
| `:core:database` | `RecallDatabase`, Room entities, DAOs, `@Fts4`, `VectorBlobCodec`, TypeConverters, Migrations | Room, `:core:model` |
| `:core:datastore` | `UserPreferencesRepository`, Proto/Preferences DataStore, Keystore AES-GCM cipher wrapper | DataStore, `:core:security` |
| `:core:security` | `BiometricGate`, `KeystoreManager`, `SensitiveContentPolicy`, `LogRedactor` | `androidx.biometric`, `:core:common` |
| `:core:media` | `MediaIngestionHelper`, URI permission persistence, app-private staging/thumbnail store, SHA-256 hashing, `DemoDatasetSeeder`, safe bitmap decoder | ExifInterface, `:core:common`, `:core:model` |
| `:core:ai` | `OcrEngine` (ML Kit Latin + Devanagari), `TextEmbedder` (LiteRT/MediaPipe), `EntityExtractor`, `CategoryClassifier`, `PerceptualHasher` (`dHash`/`pHash`) | ML Kit, LiteRT, `:core:model`, `:core:common` |
| `:core:retrieval` | `QueryParser`, `LexicalScorer`, `InMemoryVectorIndex`, `HybridSearchEngine` (RRF + Reranker), `AskRecallEngine`, `MemoryGraphEngine`, `DuplicateFinder` | `:core:database`, `:core:ai`, `:core:model` |
| `:core:notifications` | `ReminderScheduler` (WorkManager + `AlarmManager`), `NotificationChannels`, `BootAndTimezoneReceiver` | WorkManager, `:core:model`, `:core:database` |
| `:core:ui` | Material 3 theme (`RecallTheme`), typography, spacing tokens, `RecallLensOverlay`, `ScreenshotCard`, `ConfidenceBadge`, `EmptyStateView` | Compose BOM, Material 3, Coil 3 |
| `:feature:onboarding` | Splash routing, onboarding pager, permission/privacy explainer, demo dataset trigger | `:core:ui`, `:core:media`, `:core:datastore` |
| `:feature:home` | Home dashboard, quick stats, recent memories, pending reminder/memory suggestions, quick import FAB | `:core:ui`, `:core:retrieval`, `:core:database` |
| `:feature:ingestion` | Photo Picker launcher, Share receiver UI, indexing queue status, cancel/retry/recovery screen | `:core:ui`, `:core:media`, WorkManager |
| `:feature:search` | Natural language search bar, filter chips, parsed query preview, ranked results with explanation chips | `:core:ui`, `:core:retrieval` |
| `:feature:lens` | Screenshot viewer (zoom/pan), Recall Lens bounding boxes, text selection, entity sheet, smart actions | `:core:ui`, `:core:ai`, `:core:retrieval` |
| `:feature:collections` | 12 Smart Collections grid, custom collections, favorites, collection details, multi-label editor | `:core:ui`, `:core:database` |
| `:feature:reminders` | Suggested & active reminders, create/edit/reschedule sheet, notification permission prompt | `:core:ui`, `:core:notifications`, `:core:database` |
| `:feature:ask` | Ask Recall conversational extractive QA screen, suggested prompts, grounded evidence cards | `:core:ui`, `:core:retrieval` |
| `:feature:memories` | Connected Memories cluster feed, trip/event bundles, accept/edit/reject controls | `:core:ui`, `:core:retrieval`, `:core:database` |
| `:feature:clean` | Recall Clean duplicate groups, clutter insights, batch review, user-confirmed deletion | `:core:ui`, `:core:retrieval`, `:core:media` |
| `:feature:settings` | Privacy & Security controls, Biometric lock toggle, index wipe, model info, About/Licenses/Help | `:core:ui`, `:core:security`, `:core:datastore` |

---

## 3. Core Repository & Engine Interfaces (Domain Contracts)

```kotlin
// :core:model / domain contracts implemented in :core:*

interface ScreenshotRepository {
    fun observeAll(includeSensitive: Boolean): Flow<List<ScreenshotSummary>>
    fun observeById(id: String): Flow<ScreenshotDetail?>
    fun observeIndexingJobs(): Flow<List<IndexingJobStatus>>
    suspend fun enqueueImport(uris: List<ImportedSource>): AppResult<ImportBatchSummary>
    suspend fun retryFailedJobs(): AppResult<Int>
    suspend fun cancelActiveJobs(): AppResult<Unit>
    suspend fun deleteScreenshots(ids: List<String>, deleteSystemMedia: Boolean): AppResult<CleanupResult>
    suspend fun wipeAllIndexData(): AppResult<Unit>
}

interface OcrEngine {
    val engineVersion: Int
    val supportedScripts: Set<OcrScript> // LATIN, DEVANAGARI
    suspend fun recognize(bitmap: Bitmap, screenshotId: String): AppResult<OcrDocument>
}

interface TextEmbedder {
    val modelId: String
    val modelVersion: Int
    val dimension: Int
    suspend fun embed(text: String): AppResult<FloatArray>
    suspend fun embedBatch(texts: List<String>): AppResult<List<FloatArray>>
}

interface SearchRepository {
    suspend fun search(query: SearchQuery): AppResult<SearchResponse>
    suspend fun warmupVectorIndex(): AppResult<Unit>
}

interface AskRecallEngine {
    suspend fun answer(question: String, includeSensitive: Boolean): AppResult<QaResponse>
}

interface EntityExtractor {
    fun extract(ocrDocument: OcrDocument): List<ExtractedEntity>
}

interface CollectionRepository {
    fun observeCollections(): Flow<List<CollectionWithCount>>
    suspend fun updateScreenshotCategories(screenshotId: String, categoryIds: List<String>): AppResult<Unit>
    suspend fun createCustomCollection(name: String): AppResult<String>
    suspend fun toggleFavorite(screenshotId: String): AppResult<Unit>
}

interface ReminderRepository {
    fun observeReminders(): Flow<List<ReminderItem>>
    suspend fun confirmReminder(suggestionId: String, schedule: ReminderSchedule): AppResult<Unit>
    suspend fun dismissSuggestion(suggestionId: String): AppResult<Unit>
    suspend fun deleteReminder(reminderId: String): AppResult<Unit>
}

interface MemoryGraphRepository {
    fun observeClusters(): Flow<List<MemoryCluster>>
    suspend fun recomputeClusters(): AppResult<Int>
    suspend fun acceptCluster(clusterId: String, title: String?): AppResult<Unit>
    suspend fun rejectCluster(clusterId: String): AppResult<Unit>
}
```

---

## 4. Screenshot Ingestion & Processing Pipeline

Designed as an **idempotent, resumable, crash-safe state machine** orchestrated by **WorkManager**:

```text
[Photo Picker / Share Intent / Demo Seeder]
   │
   ▼  (Stage 1: Staging & Dedup — IngestionCoordinator)
1. Validate MIME & image header; compute SHA-256 stream hash
2. Check existing `screenshots` by `sha256`:
   - If exact match & status == INDEXED -> skip (link/refresh URI if needed)
   - If Share Intent (transient grant) -> copy to `filesDir/media/<sha256>.webp|png`
   - If Photo Picker -> call `takePersistableUriPermission()`, store `sourceUri`
3. Generate WebP thumbnail (`filesDir/thumbs/<id>.webp`, <= 512 px)
4. Insert row with `status = QUEUED`, enqueue `IndexScreenshotWorker` (UniqueWork per `screenshotId` or batched)
   │
   ▼  (Stage 2: Per-Screenshot Processing — IndexScreenshotWorker on Dispatchers.Default/IO)
5. Decode bounded bitmap (`inSampleSize` <= 2560 px max edge) + apply EXIF orientation
   - On decode error -> mark `status = FAILED_CORRUPT`, stop cleanly
6. Compute perceptual hash (`dHash` 64-bit + `pHash` 64-bit)
7. Run `OcrEngine.recognize()` (Latin + Devanagari; merge non-overlapping blocks/lines)
   - Normalize text (NFKC, whitespace normalization, digit/currency normalization)
8. Run `EntityExtractor.extract()` -> structured entities + potential deadline candidates
9. Run `CategoryClassifier.classify()` -> multi-label scores across 12 categories + `isSensitive` flag
10. Chunk OCR text (sliding window <= max model tokens, preserving sentence/block boundaries)
    and run `TextEmbedder.embedBatch()` -> L2-normalize -> quantize to `Int8` + scale factor
11. Single Atomic Room `@Transaction`:
    - Upsert `ocr_documents`, `ocr_blocks`, `screenshot_fts`
    - Replace `extracted_entities`, `screenshot_categories`, `reminder_suggestions`
    - Upsert `screenshot_embeddings` & `chunk_embeddings`
    - Update `screenshots.status = INDEXED`, `ocrVersion`, `embeddingModelVersion`
12. Refresh `InMemoryVectorIndex` incrementally; trigger debounced `RecomputeMemoriesWorker` & `DuplicateScanWorker`
```

### Failure & Recovery Semantics
- **Process Death / Reboot:** WorkManager automatically restarts incomplete `ENQUEUED` / `RUNNING` workers. Every stage checks/replaces cleanly via Room `@Transaction` (`OnConflictStrategy.REPLACE` or atomic delete+insert), preventing partial/corrupted state.
- **Permission Revoked / Gallery File Deleted:** If `ContentResolver.openInputStream(sourceUri)` throws `SecurityException` or `FileNotFoundException` when viewing full-res image, Recall marks `mediaStatus = MEDIA_UNAVAILABLE`, displays the cached thumbnail + indexed OCR/entities, and offers *"Relocate or Remove from Recall"*.
- **Model Asset Missing / Init Error:** Worker transitions to `FAILED_MODEL_ERROR`, logs redacted error code, surfaces actionable retry banner, and never silently drops screenshots.

---

## 5. Threading & Concurrency Model

- `@IoDispatcher`: File I/O, ContentResolver reads, SHA-256 hashing, thumbnail generation, Room queries.
- `@DefaultDispatcher`: Perceptual hashing, entity regex/NLP extraction, BM25 lexical scoring, vector cosine dot-product scan, RRF fusion, memory graph clustering.
- `@InferenceDispatcher`: Single-consumer or bounded-concurrency (max 1–2 parallel) dispatcher for ML Kit OCR and LiteRT embedding inference to bound peak RAM (<150 MB extra heap/native) and prevent thermal throttling.
- `@MainDispatcher`: Compose state emission only.
