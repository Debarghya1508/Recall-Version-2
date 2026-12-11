# Database Schema Specification — Recall

> **Persistence Engine:** Room (`RecallDatabase`, SQLite + `@Fts4`) — Single Source of Truth (`ADR-003`, `ADR-004`)  
> **Related Docs:** [ARCHITECTURE.md](ARCHITECTURE.md) | [AI_ML_SPEC.md](AI_ML_SPEC.md) | [SECURITY.md](SECURITY.md)

---

## 1. Entity-Relationship Overview

```text
screenshots (1) ──── (1) ocr_documents (1) ──── (*) ocr_blocks
     │                                               ▲
     ├── (1) screenshot_fts (@Fts4)                  │ (provenance)
     ├── (*) screenshot_embeddings / chunk_embeddings│
     ├── (*) extracted_entities ─────────────────────┘
     ├── (*) screenshot_categories (*) ──── (1) collections
     ├── (*) reminder_suggestions (0..1) ──── (1) reminders
     ├── (*) memory_cluster_members (*) ──── (1) memory_clusters
     └── (*) duplicate_group_members (*) ──── (1) duplicate_groups
```

---

## 2. Room Tables, Columns & Indexes

### 2.1 `screenshots` (Core Item Table)
| Column | Type | Constraints / Notes |
| :--- | :--- | :--- |
| `id` | `TEXT PK` | UUIDv4 |
| `sha256` | `TEXT NOT NULL` | Unique index (`idx_screenshots_sha256`) for exact dedup |
| `source_type` | `TEXT NOT NULL` | `PHOTO_PICKER`, `SHARE_INTENT`, `DEMO` |
| `source_uri` | `TEXT` | Persistable content URI if available |
| `private_media_path` | `TEXT` | App-private file path (for Share/Demo/cached) |
| `thumbnail_path` | `TEXT` | App-private WebP thumbnail (`<=512px`) |
| `media_status` | `TEXT NOT NULL` | `AVAILABLE`, `MEDIA_UNAVAILABLE`, `CORRUPT` |
| `indexing_status` | `TEXT NOT NULL` | `QUEUED`, `PROCESSING`, `INDEXED`, `FAILED_CORRUPT`, `FAILED_MODEL` (Indexed) |
| `failure_reason` | `TEXT` | Redacted error code |
| `width` / `height` | `INTEGER` | Canonical post-EXIF dimensions |
| `file_size_bytes` | `INTEGER` | Size for Recall Clean reporting |
| `captured_at_ms` | `INTEGER NOT NULL` | EXIF / MediaStore capture date (`idx_screenshots_captured`) |
| `content_date_ms` | `INTEGER` | Primary extracted event/receipt date (`idx_screenshots_content_date`) |
| `imported_at_ms` | `INTEGER NOT NULL` | Ingestion timestamp |
| `dhash` | `INTEGER` | 64-bit perceptual difference hash (`idx_screenshots_dhash`) |
| `phash` | `INTEGER` | 64-bit perceptual DCT hash |
| `is_favorite` | `INTEGER NOT NULL` | Default `0` |
| `is_sensitive` | `INTEGER NOT NULL` | Default `0` (`idx_screenshots_sensitive`) |
| `is_demo` | `INTEGER NOT NULL` | Default `0` |
| `ocr_version` | `INTEGER NOT NULL` | Default `0` |
| `embedding_model_version` | `INTEGER NOT NULL` | Default `0` |
| `visual_tags` | `TEXT NOT NULL` | Comma-separated ML Kit Image Labeling tags (v2) |
| `dominant_colors` | `TEXT NOT NULL` | Comma-separated HSV color labels (`Blue, White`, v2) |
| `color_signature` | `INTEGER NOT NULL` | Packed 64-bit sampled palette signature for visual similarity (v2) |
| `is_vaulted` | `INTEGER NOT NULL` | Default `0` (`1` when AES-256-GCM copy is stored in app Vault, v2) |
| `vault_encrypted_path` | `TEXT` | Relative path inside `filesDir/vault/` when vaulted (v2) |

### 2.2 `ocr_documents` & `ocr_blocks`
- **`ocr_documents`:** `screenshot_id` (PK, FK -> `screenshots.id` `CASCADE`), `raw_text`, `normalized_text`, `detected_scripts` (CSV: `LATIN,DEVANAGARI`), `word_count`, `ocr_engine_version`, `processed_at_ms`.
- **`ocr_blocks`:** `id` (`TEXT PK`), `screenshot_id` (FK `CASCADE`, indexed), `block_index`, `text`, `left_norm`, `top_norm`, `right_norm`, `bottom_norm` (`REAL` normalized `[0f..1f]`), `script`. (Line/element JSON or normalized `lines_json` stored per block to avoid excessive row explosion on dense code screenshots while preserving exact bounding-box selection).

### 2.3 `screenshot_fts` (`@Fts4`)
- `@Fts4(tokenizer = FtsOptions.TOKENIZER_UNICODE61)` (supported across API 26+ without bundled SQLite).
- Indexed columns: `screenshot_id` (unindexed/stored), `normalized_text`, `entity_tokens`, `collection_labels`, `visual_tokens` (v2).
- Kept strictly synchronized inside the same `@Transaction` as `ocr_documents` and `extracted_entities`.

### 2.4 `embeddings` (Unified Screenshot & Chunk Vectors)
| Column | Type | Notes |
| :--- | :--- | :--- |
| `id` | `TEXT PK` | UUID |
| `screenshot_id` | `TEXT NOT NULL` | FK -> `screenshots.id` `CASCADE` (Indexed) |
| `chunk_index` | `INTEGER NOT NULL` | `-1` = screenshot summary; `-2` = visual object/color context; `0..N` = block chunks |
| `block_id` | `TEXT` | Nullable reference to source `ocr_blocks.id` |
| `model_id` | `TEXT NOT NULL` | e.g., `minilm-l6-v2-int8` or `use-lite` |
| `model_version` | `INTEGER NOT NULL` | Indexed for incremental re-embedding |
| `dimension` | `INTEGER NOT NULL` | e.g., `100` or `384` |
| `quantization` | `TEXT NOT NULL` | `INT8_L2` or `FLOAT32_L2` |
| `scale` | `REAL NOT NULL` | Dequantization factor (`1.0f` for Float32) |
| `vector_blob` | `BLOB NOT NULL` | Packed little-endian `ByteArray` |

### 2.5 `extracted_entities`
- `id` (`TEXT PK`), `screenshot_id` (FK `CASCADE`, indexed), `block_id` (nullable), `entity_type` (Indexed: `PHONE`, `EMAIL`, `URL`, `DATE_TIME`, `AMOUNT`, `UPI_ID`, `TXN_ID`, `PNR`, `TRACKING_ID`, `ORG`, `DEADLINE`, `QR_CODE`, `BARCODE`, `WIFI_CONFIG`), `raw_value`, `normalized_value` (Indexed for exact lookup), `numeric_value` (`REAL` nullable for range queries like `"under 1000"`), `currency` (`TEXT` nullable), `epoch_ms` (`INTEGER` nullable), `confidence` (`TEXT`: `HIGH`, `MEDIUM`, `LOW`), `left_norm`, `top_norm`, `right_norm`, `bottom_norm`.
- **Sensitive Protection:** When `screenshots.is_sensitive == 1`, `raw_value` / sensitive payload can be optionally Keystore-encrypted or excluded from non-authenticated queries at DAO boundary (`WHERE s.is_sensitive = 0 OR :includeSensitive = 1`).

### 2.6 `collections` & `screenshot_categories`
- **`collections`:** `id` (`TEXT PK`), `name`, `is_system` (`1` for the 12 built-in smart categories, `0` for custom), `is_sensitive_masked` (`1` for Sensitive Info), `sort_order`.
- **`screenshot_categories`:** Composite PK `(screenshot_id, collection_id)`, FK `CASCADE` on both, `confidence` (`REAL`), `is_user_locked` (`INTEGER`).

### 2.7 `reminder_suggestions` & `reminders`
- **`reminder_suggestions`:** `id` (`TEXT PK`), `screenshot_id` (FK `CASCADE`), `entity_id` (nullable), `suggested_title`, `trigger_at_ms`, `status` (`PENDING`, `ACCEPTED`, `DISMISSED`).
- **`reminders`:** `id` (`TEXT PK`), `screenshot_id` (FK `SET NULL` or `CASCADE`), `title`, `notes`, `trigger_at_ms` (Indexed), `timezone_id`, `is_exact_requested`, `status` (`SCHEDULED`, `FIRED`, `CANCELLED`), `notification_id` (`INTEGER`).

### 2.8 `memory_clusters`, `memory_cluster_members` & `rejected_memory_pairs`
- **`memory_clusters`:** `id` (`TEXT PK`), `title`, `cluster_type` (`TRIP`, `EVENT`, `PROJECT`, `FINANCE_SERIES`, `CUSTOM`), `status` (`SUGGESTED`, `ACCEPTED`, `REJECTED`), `start_ms`, `end_ms`, `confidence`.
- **`memory_cluster_members`:** Composite PK `(cluster_id, screenshot_id)`, FK `CASCADE`.
- **`rejected_memory_pairs`:** Composite PK `(screenshot_a_id, screenshot_b_id)` (canonical sorted IDs) so rejected suggestions never reappear.

### 2.9 `duplicate_groups` & `duplicate_group_members`
- **`duplicate_groups`:** `id` (`TEXT PK`), `group_type` (`EXACT`, `NEAR_DUPLICATE`, `CLUTTER`), `dismissed` (`INTEGER`).
- **`duplicate_group_members`:** `(group_id, screenshot_id)`, `is_recommended_keep` (`INTEGER`), `similarity_score` (`REAL`).

### 2.10 `search_history`
- `id` (`INTEGER PK AUTOINCREMENT`), `query_text` (`TEXT UNIQUE`), `last_searched_ms` (`INTEGER`). Cleared via Settings.

---

## 3. Migration & Integrity Strategy

1. **Exported Schemas:** Enable `ksp { arg("room.schemaLocation", "$projectDir/schemas") }` in `:core:database` and commit every version JSON to Git.
2. **Explicit Migrations Only:** `fallbackToDestructiveMigration()` is **strictly prohibited** in release builds. Every schema increment ships an explicit `Migration(from, to)` tested with Room `MigrationTestHelper` in instrumentation tests (`RecallDatabase` is currently at **`version = 2`**, with `MIGRATION_1_2` in `RecallMigrations.kt` adding v2 visual/vault columns and rebuilding `screenshot_fts` with `visual_tokens`).
3. **Consistency Repair:** On app startup (off main thread), a lightweight integrity check ensures any `PROCESSING` rows interrupted by force-stop are reset to `QUEUED` and re-enqueued into WorkManager, and `InMemoryVectorIndex` loads strictly `INDEXED` rows.
