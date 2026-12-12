# Recall — Offline Personal Visual Memory

> **Capture anything. Find everything.**  
> **Offline. Intelligent. Private.**

Recall is a privacy-first, commercial-grade Android productivity application developed for ChiSquareX that transforms unstructured device screenshots into an intelligent, searchable, interconnected, and actionable visual memory system—completely on-device and offline (`zero INTERNET permission`).

---

## Core Capabilities (v1.1 Power Pack)

- **Automatic All-Photos & Screenshot Ingestion:** Opt-in automatic MediaStore discovery across all photos (`DCIM/Camera`, `Pictures/Screenshots`, `Downloads`, messaging media — `All Photos` default or `Screenshots Only` scope) via `ContentObserver` + `WorkManager` `ContentUriTrigger` (`ADR-025`), paired with permissionless Android Photo Picker, Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`), SHA-256 deduplication, and a bundled synthetic demo dataset.
- **Offline OCR & Visual AI (`ADR-026`):** On-device Latin & Devanagari text extraction with bounding boxes (ML Kit Text Recognition v2 `16.0.1`), **offline object/scene labeling** (`image-labeling:17.0.9`), **QR/Barcode/Wi-Fi/UPI payload scanning** (`barcode-scanning:17.3.0`), and **dominant color palette extraction** so textless photos are searchable by object or color and matchable via **Find Visually Similar Photos**.
- **Semantic Embeddings & Hybrid Retrieval (`ADR-026`):** Bundles `all-MiniLM-L6-v2-int8.tflite` + WordPiece `vocab.txt` on LiteRT `1.4.2`, fused with SQLite `@Fts4` lexical search (plus visual tokens), **bounded Damerau-Levenshtein typo tolerance**, exact entity matching (PNR, UPI IDs, amounts, transaction IDs, QR/Wi-Fi), scrollable **filter & sort chips** (`All Media`, `QR & Barcodes`, `Visual / Objects`, `Favorites`, `Amount ↓`), temporal/category filters, RRF, and entity-aware reranking.
- **Smart Collections & Batch Selection UX:** Multi-label classification across 12 categories with confidence scores, custom collections, favorites, locked user overrides, sensitive preview masking, and Home long-press **Multi-Select Batch Action Bar** (`Star` / `Sensitive` / `Remove`).
- **Recall Lens & AES-256-GCM Private Vault:** Interactive bounding-box overlay with `CustomAccessibilityAction` TalkBack support, text selection, structured entity extraction (incl. `QR_CODE`, `BARCODE`, `WIFI_CONFIG`), visual tags & color chips, **Find Similar** sheet, `"Share"` OCR text, user-confirmed smart actions, and optional **AES-256-GCM Private Vault** encryption backed by Android Keystore with RAM-only decryption and consent-gated `MediaStore.createDeleteRequest` original removal.
- **Recall Remind:** Deadline extraction with user-confirmed reminders, inexact dual `AlarmManager` + `WorkManager` scheduling (zero `USE_EXACT_ALARM`), sensitive notification redaction, and reboot/timezone recovery.
- **Ask Recall & Offline Spend Insights:** Offline extractive QA with highlighted OCR block citations, deterministic numeric safety gates, and an offline **`SpendAnalyticsCard`** (`30d` / `90d` / `365d` totals, category chips, and monthly spend trends).
- **Connected Memories & Home Screen Widget:** Cross-screenshot graph discovery grouping related receipts, bookings, and itineraries, plus a native **`RecallSearchWidgetProvider`** with direct deep-links into Search and Ask Recall.
- **Recall Clean (`ADR-027`):** Exact SHA-256 + 8-band 16-bit LSH perceptual duplicate detection (`Strict` / `Balanced` / `Broad`), EXIF-aware hashing, OCR/palette variant matching, numeric/UPI/order-ID guardrails, side-by-side comparison modal, one-tap extra selection, and system-confirmed `MediaStore.createDeleteRequest` cleanup.
- **Production Operations & Diagnostics (`ADR-027`):** Automatic full-scan MediaStore deletion reconciliation, Coil 3 RAM/disk cache bounds, serialized worker decode/ML inference (`Semaphore(1)`), and live `Settings -> Library & Index Diagnostics` (`Sync Media Now` & `Trim Cache`).
- **Privacy & Security:** Zero `INTERNET`/`ACCESS_NETWORK_STATE`/`USE_EXACT_ALARM` permissions, opt-in `READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` with manual Photo Picker fallback, `allowBackup="false"`, `BiometricPrompt` app lock (`0s`/`60s`/`300s` grace), dynamic `FLAG_SECURE`, Keystore AES-GCM, PII-redacted logging, and full index + vault wipe.

---

## Project Status

- **Current Milestone:** **v1.4.1 Flagship Production Release Ready (`versionCode = 5`)**
- **Release Bundle:** R8-minified `app-release.aab` (`82.53 MB`, `arm64-v8a` filtered bundle entries `45.20 MB` incl. Play metadata), all 64-bit native `.so` libraries verified at **16 KB (`0x4000`) ELF `PT_LOAD` alignment** (`ADR-026`, unchanged native libs in `v1.4.1`).
- **Automated Verification:** `112/112` JVM & Robolectric tests across `47` suites passing + `6/6` instrumentation tests across 3 suites on physical `OPPO CPH2737` (Room `v1 -> v2` migration, 3,000-row `CursorWindow` guardrail, LiteRT ARM64 embedding, 1,000-item hybrid benchmark); `ktlintCheck`, `detekt`, `lintDebug`, `assembleRelease`, and `bundleRelease` green. See [docs/AUDIT_REPORT.md](docs/AUDIT_REPORT.md), [docs/PROGRESS.md](docs/PROGRESS.md), and [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md).

---

## Building & Testing

```powershell
# Run full lint, static analysis, unit/Robolectric tests & debug APK
.\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest assembleDebug lintDebug --no-daemon

# Build R8-minified release AAB (unsigned unless keystore.properties or RECALL_RELEASE_* env vars are set)
.\gradlew.bat :app:bundleRelease --no-daemon
```

See [keystore.properties.example](keystore.properties.example) for release upload signing setup without committing credentials.

---

## Documentation Map

- [AGENTS.md](AGENTS.md) — Engineering rules and governance for all contributors
- [docs/RECALL_MASTER_SPECIFICATION.md](docs/RECALL_MASTER_SPECIFICATION.md) — Master product & system specification
- [docs/PRD.md](docs/PRD.md) — Detailed Product Requirements Document
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — 22-module Clean Architecture & pipelines
- [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) — Material 3 theme & 17-screen UI/UX specification
- [docs/AI_ML_SPEC.md](docs/AI_ML_SPEC.md) — OCR, embeddings, hybrid retrieval, QA, and evaluation design
- [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) — Room schema, FTS4, vector storage, migrations
- [docs/SECURITY.md](docs/SECURITY.md) — Threat model, Keystore, biometrics, privacy architecture
- [docs/TESTING.md](docs/TESTING.md) & [docs/AUDIT_REPORT.md](docs/AUDIT_REPORT.md) — Test pyramid, audit report & quality gates
- [docs/PERFORMANCE.md](docs/PERFORMANCE.md) — Scale benchmarks (100–10,000 screenshots) & budgets
- [docs/PLAY_STORE.md](docs/PLAY_STORE.md) & [docs/PRIVACY_POLICY.md](docs/PRIVACY_POLICY.md) — Play Console submission packet, ELF audit & Privacy Policy
- [THIRD_PARTY_LICENSES.md](THIRD_PARTY_LICENSES.md) — Third-party library & ML model attributions
- [docs/DECISIONS.md](docs/DECISIONS.md) — Architecture Decision Records (`ADR-001`–`ADR-027`)
- [docs/PROGRESS.md](docs/PROGRESS.md) & [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) — Live milestone status & remaining environment gates
