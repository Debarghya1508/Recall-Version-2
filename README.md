# Recall — Offline Personal Visual Memory

> **Capture anything. Find everything.**  
> **Offline. Intelligent. Private.**

Recall is a privacy-first, commercial-grade Android productivity application developed for ChiSquareX that transforms unstructured device screenshots into an intelligent, searchable, interconnected, and actionable visual memory system—completely on-device and offline (`zero INTERNET permission`).

---

## Core Capabilities (v1.0.0)

- **Automatic All-Photos & Screenshot Ingestion:** Opt-in automatic MediaStore discovery across all photos (`DCIM/Camera`, `Pictures/Screenshots`, `Downloads`, messaging media — `All Photos` default or `Screenshots Only` scope) via `ContentObserver` + `WorkManager` `ContentUriTrigger` (`ADR-025`), paired with permissionless Android Photo Picker, Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`), SHA-256 deduplication, and a bundled synthetic demo dataset.
- **Offline OCR Intelligence:** On-device Latin & Devanagari text extraction with hierarchical bounding boxes (blocks, lines, elements) via bundled Google ML Kit Text Recognition v2 (`16.0.1`).
- **Semantic Embeddings & Hybrid Retrieval:** Bundles `all-MiniLM-L6-v2-int8.tflite` + WordPiece `vocab.txt` on LiteRT `1.4.2`, fused with SQLite `@Fts4` lexical search, exact entity matching (PNR, UPI IDs, amounts, transaction IDs), temporal/category filters, RRF, and entity-aware reranking.
- **Smart Collections:** Multi-label classification across 12 categories with confidence scores, custom collections, favorites, locked user overrides, and sensitive preview masking.
- **Recall Lens:** Interactive bounding-box overlay with `CustomAccessibilityAction` TalkBack support, text selection, structured entity extraction (11 types), and user-confirmed smart actions.
- **Recall Remind:** Deadline extraction with user-confirmed reminders, inexact dual `AlarmManager` + `WorkManager` scheduling (zero `USE_EXACT_ALARM`), sensitive notification redaction, and reboot/timezone recovery.
- **Ask Recall:** Offline extractive QA with highlighted OCR block citations and deterministic numeric safety gates.
- **Connected Memories:** Cross-screenshot graph discovery grouping related receipts, bookings, and itineraries with accept/rename/edit/reject controls.
- **Recall Clean:** Exact SHA-256 + zero-mean 2D-DCT `pHash`/`dHash` near-duplicate detection with receipt-template guardrails and system-confirmed `MediaStore.createDeleteRequest` cleanup.
- **Privacy & Security:** Zero `INTERNET`/`ACCESS_NETWORK_STATE`/`USE_EXACT_ALARM` permissions, opt-in `READ_MEDIA_IMAGES` / `READ_MEDIA_VISUAL_USER_SELECTED` with manual Photo Picker fallback, `allowBackup="false"`, `BiometricPrompt` app lock (`0s`/`60s`/`300s` grace), dynamic `FLAG_SECURE`, Keystore AES-GCM, PII-redacted logging, and full index wipe.

---

## Project Status

- **Current Milestone:** **v1.0.0 Release Candidate — Phases 0–14 Complete**
- **Release Bundle:** R8-minified `app-release.aab` (`52.98 MB`, single `arm64-v8a` compressed payload `~30.48 MB`), all 64-bit native `.so` libraries verified at **16 KB (`0x4000`) ELF `PT_LOAD` alignment**.
- **Automated Verification:** `95/95` JVM & Robolectric tests across 42 suites passing + `4/4` instrumentation tests on physical `OPPO CPH2737`; `ktlintCheck`, `detekt`, `lintDebug`, `assembleRelease`, and `bundleRelease` green. See [docs/AUDIT_REPORT.md](docs/AUDIT_REPORT.md), [docs/PROGRESS.md](docs/PROGRESS.md), and [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) for device-gated checks (`ENV-001`, `ENV-002`).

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
- [docs/DECISIONS.md](docs/DECISIONS.md) — Architecture Decision Records (`ADR-001`–`ADR-025`)
- [docs/PROGRESS.md](docs/PROGRESS.md) & [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) — Live milestone status & remaining environment gates
