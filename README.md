# Recall — Offline Personal Visual Memory

> **Capture anything. Find everything.**  
> **Offline. Intelligent. Private.**

Recall is a privacy-first, commercial-grade Android productivity application developed for ChiSquareX that transforms unstructured device screenshots into an intelligent, searchable, interconnected, and actionable visual memory system—completely on-device and offline.

---

## Core Capabilities

- **Permissionless Screenshot Ingestion (v1.0):** Import via Android Photo Picker, Share Intent (`ACTION_SEND` / `ACTION_SEND_MULTIPLE`), or explore immediately using a bundled synthetic demo dataset.
- **Offline OCR Intelligence:** On-device Latin & Devanagari text extraction with hierarchical bounding boxes (blocks, lines, elements) via bundled Google ML Kit Text Recognition v2.
- **Hybrid Retrieval Engine:** Combines SQLite FTS4 lexical search, on-device dense semantic embeddings, exact entity matching (PNR, UPI IDs, amounts, transaction IDs), temporal/category filters, Reciprocal Rank Fusion (RRF), and entity-aware reranking.
- **Smart Collections:** Multi-label automatic categorization across 12 categories with confidence scores, custom collections, favorites, and sensitive-content masking.
- **Recall Lens:** Interactive bounding-box overlay, text selection, structured entity extraction (UPI IDs, amounts, dates, URLs, phones, emails, PNRs, tracking IDs), and user-confirmed smart actions.
- **Recall Remind:** Deadline/event detection with user-confirmed reminder creation and local notifications.
- **Ask Recall:** Offline extractive question answering with source screenshot citations and highlighted evidence.
- **Connected Memories:** Cross-screenshot relationship discovery linking related trips, purchases, or projects.
- **Recall Clean:** Exact SHA-256 and perceptual-hash near-duplicate detection with user-confirmed cleanup.
- **Privacy & Security:** Zero `INTERNET` permission in v1.0, BiometricPrompt app lock, Android Keystore encryption for sensitive metadata, sensitive-item search exclusion, and PII-redacted logging.

---

## Project Status

- **Current Phase:** Phase 0 — Product Specification & Engineering Planning (**Complete / Pending Environment Setup for Phase 1**)
- **Build Status:** Not yet initialized (Phase 1 initializes the Android Gradle project once JDK, Android SDK, and Git are configured).

See [docs/PROGRESS.md](docs/PROGRESS.md) for live status and [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) for current environment prerequisites.

---

## Documentation Map

- [AGENTS.md](AGENTS.md) — Engineering rules and governance for all contributors
- [docs/RECALL_MASTER_SPECIFICATION.md](docs/RECALL_MASTER_SPECIFICATION.md) — Master product & system specification
- [docs/PRD.md](docs/PRD.md) — Detailed Product Requirements Document
- [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) — Modular Clean Architecture & pipelines
- [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) — Material 3 theme & 17-screen UI/UX specification
- [docs/AI_ML_SPEC.md](docs/AI_ML_SPEC.md) — OCR, embeddings, hybrid retrieval, QA, and evaluation design
- [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) — Room schema, FTS4, vector storage, migrations
- [docs/SECURITY.md](docs/SECURITY.md) — Threat model, Keystore, biometrics, privacy architecture
- [docs/TESTING.md](docs/TESTING.md) — Test pyramid, benchmarks, and audit plan
- [docs/PERFORMANCE.md](docs/PERFORMANCE.md) — Targets and scale budgets (100–10,000 screenshots)
- [docs/PLAY_STORE.md](docs/PLAY_STORE.md) — Google Play policies, Data Safety, licensing
- [docs/ROADMAP.md](docs/ROADMAP.md) — Phases 0–14 execution plan
- [docs/DECISIONS.md](docs/DECISIONS.md) — Architecture Decision Records (ADRs)
- [docs/PROGRESS.md](docs/PROGRESS.md) — Milestone tracking
- [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) — Risks, technical debt, and open gaps

---

## Prerequisites for Building (Phase 1+)

- Android Studio (Ladybug / Meerkat / Narwhal or newer with AGP 8.7+ support)
- JDK 17 or JDK 21
- Android SDK Platform 36 (`compileSdk = 36`, `targetSdk = 36`), Build-Tools 35/36, NDK r28+ (if native verification/SIMD is added)
- Git & GitHub CLI (`gh`) for repository initialization and remote push to `Recall Version 2`
