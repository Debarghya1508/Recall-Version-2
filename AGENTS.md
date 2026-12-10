# AGENTS.md — Persistent Engineering Governance for Recall

> **Repository:** Recall (Android — Offline Personal Visual Memory)  
> **Organization / Context:** ChiSquareX Internship — Commercial Consumer Product (Google Play Target)  
> **Tagline:** *Capture anything. Find everything.*  
> **Philosophy:** *Offline. Intelligent. Private.*

This file governs all AI coding agents and human contributors working in this repository. Read this file and the referenced specification documents **before** designing, implementing, or modifying any code.

---

## 1. Documentation Hierarchy & Source of Truth

Avoid inventing requirements or duplicating canonical definitions. Always defer to the authoritative document for each domain:

| Tier | Document | Authoritative Scope |
| :--- | :--- | :--- |
| **0 (Governance)** | [AGENTS.md](AGENTS.md) | Mandatory rules, coding conventions, verification gates, and doc pointers |
| **1 (Master)** | [docs/RECALL_MASTER_SPECIFICATION.md](docs/RECALL_MASTER_SPECIFICATION.md) | Product vision, v1.0 vs post-v1.0 scope boundaries, 12-module system overview |
| **1 (Decisions)** | [docs/DECISIONS.md](docs/DECISIONS.md) | Architecture Decision Records (ADRs) resolving trade-offs and contradictions |
| **2 (Product)** | [docs/PRD.md](docs/PRD.md) | User personas, functional requirements (FRs), acceptance criteria, non-goals |
| **2 (Architecture)** | [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) | Gradle module boundaries, Clean Architecture layers, DI, pipelines, interfaces |
| **2 (UI/UX)** | [docs/DESIGN_SYSTEM.md](docs/DESIGN_SYSTEM.md) | Theme tokens, typography, 17 screen specs, navigation graph, accessibility |
| **2 (AI/ML)** | [docs/AI_ML_SPEC.md](docs/AI_ML_SPEC.md) | OCR, embeddings, hybrid retrieval, entity extraction, QA, visual search, eval |
| **2 (Data)** | [docs/DATABASE_SCHEMA.md](docs/DATABASE_SCHEMA.md) | Room entities, `@Fts4` tables, vector blobs, indexes, migration strategy |
| **2 (Security)** | [docs/SECURITY.md](docs/SECURITY.md) | Threat model, Keystore, BiometricPrompt, log redaction, vault semantics |
| **2 (Quality)** | [docs/TESTING.md](docs/TESTING.md) | Unit, instrumentation, UI, benchmark, and independent audit strategy |
| **2 (Performance)** | [docs/PERFORMANCE.md](docs/PERFORMANCE.md) | Latency, memory, size, battery targets, and scale benchmarks (100–10k) |
| **2 (Compliance)** | [docs/PLAY_STORE.md](docs/PLAY_STORE.md) | Target SDK, 16 KB alignment, Photo Picker, alarms, Data Safety, licenses |
| **3 (Execution)** | [docs/ROADMAP.md](docs/ROADMAP.md) | Phases 0–14 scope, dependencies, risks, acceptance criteria, DoD |
| **3 (Live State)** | [docs/PROGRESS.md](docs/PROGRESS.md) | Current phase status, completed milestones, environment state |
| **3 (Debt/Risks)** | [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md) | Active gaps, blocked items, technical debt, unresolved questions |

---

## 2. Mandatory Engineering Rules (Non-Negotiable)

1. **No Fake Completeness:** Never represent mocks, stubs, or placeholder UI/logic as completed features.
2. **No Fabricated Results:** Never invent benchmark numbers, test results, recall/precision metrics, or library versions.
3. **Never Conceal Failures:** Report build errors, failing tests, lint issues, and environment blocks verbatim.
4. **Offline-First & Zero Network Core:** `android.permission.INTERNET` MUST NOT be declared in `AndroidManifest.xml` for v1.0. All core AI/OCR/retrieval/QA features must work in airplane mode on first launch.
5. **No Unverified Cloud or LLM Dependencies:** Do not add cloud APIs, analytics SDKs, crash telemetry, or on-device generative LLMs unless explicitly approved by an ADR with verified feasibility.
6. **No Hardcoded Secrets:** Never hardcode API keys, salts, passwords, or cryptographic material.
7. **Privacy by Construction:** Sensitive screenshots excluded from search must never leak into widgets, notifications, previews, or unredacted logs. Never describe system gallery files as protected by Recall's app lock or private storage.
8. **Strict Main-Thread Discipline:** Image decoding, OCR, tokenization, embedding inference, perceptual hashing, vector dot-products, and database queries MUST run off `Dispatchers.Main`.
9. **User Consent for Destructive/Scheduled Actions:** Never delete screenshots automatically (`MediaStore.createDeleteRequest` / explicit user confirmation required). Never schedule reminders without user confirmation.
10. **Clean Architecture & Pragmatism:** Enforce `UI -> Domain <- Data` dependency inversion without overengineering unnecessary abstractions.
11. **Tests Alongside Code:** Every non-trivial domain use case, parser, extractor, DAO, and retrieval scorer requires automated unit/instrumentation tests before a phase is marked done.
12. **Regression Gate:** Run Gradle build, unit tests, and static checks after every milestone; fix regressions before adding new features.
13. **Update Live Docs:** Update `docs/PROGRESS.md`, `docs/DECISIONS.md`, and `docs/KNOWN_ISSUES.md` at the end of every phase or major architectural change.

---

## 3. Technology Stack Summary (Locked by ADRs)

- **Language & Build:** Kotlin `2.2.20`, Gradle Kotlin DSL (`8.14.3`), Version Catalog (`gradle/libs.versions.toml`), AGP `8.13.2`.
- **Android Targets:** `compileSdk = 36`, `targetSdk = 36` (Android 16), `minSdk = 26` (Android 8.0), 16 KB ELF page-size compliant native libraries.
- **UI:** Jetpack Compose (BOM `2026.06.01` — latest BOM targeting `compileSdk 36`), Material 3, Edge-to-Edge, Coil 3 (`3.3.0`, without network fetcher).
- **DI & Async:** Hilt (`2.58`), Kotlin Coroutines & Flow (`1.10.2`), WorkManager (`2.12.0`).
- **Persistence & Search:** Room (`2.6.x`+) + SQLite `@Fts4` (via framework SQLite on API 26+) + Room-stored L2-normalized `Int8` / `Float32` embedding blobs with in-memory cosine scan (no ObjectBox in v1.0; see `ADR-003`).
- **On-Device AI:**
  - OCR: Bundled Google ML Kit Text Recognition v2 (`text-recognition:16.0.1` + `text-recognition-devanagari:16.0.1`).
  - Embeddings: LiteRT (`com.google.ai.edge.litert:litert:1.4.2`, pure-Java runtime, 16 KB ELF aligned) running bundled `all-MiniLM-L6-v2-int8.tflite` + `vocab.txt` (`ADR-014`).
- **Security:** Android Keystore (`AES/GCM/NoPadding`), Jetpack `BiometricPrompt`, Jetpack DataStore (do **not** use deprecated `androidx.security:security-crypto`).

---

## 4. Coding & Naming Conventions

- **Packages:** `com.recall.app` root; feature packages organized cleanly under `:core:*` and `:feature:*` modules (see [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)).
- **Kotlin Style:** Official Kotlin coding conventions; explicit visibility on public module APIs; immutable `@Immutable` UI state models; sealed interfaces for UI states and results.
- **Error Handling:** Domain layer returns typed `Result` / sealed failure types rather than throwing raw exceptions across layers; log via a redacting `RecallLogger` that strips OCR text, PII, URIs, and extracted entities in release builds.
- **Docs & Comments:** Concise KDoc on public interfaces and non-obvious invariants ("why", not "what").

---

## 5. Phase Exit Checklist

Before concluding any phase:
1. Verify all phase acceptance criteria in [docs/ROADMAP.md](docs/ROADMAP.md).
2. Run available automated builds, unit tests, lint/static analysis, and record exact observed results (or explicitly record if environment blocks execution).
3. Update [docs/PROGRESS.md](docs/PROGRESS.md) and [docs/KNOWN_ISSUES.md](docs/KNOWN_ISSUES.md).
4. Emit the structured Completion Report defined in the project prompt.
