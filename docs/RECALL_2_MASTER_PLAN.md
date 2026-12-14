# RECALL 2.0 — Master Plan & Roadmap (Phases 15–32)

> **Product:** Recall (`Recall 2.0`)  
> **Philosophy:** *Capture Anything. Find Everything. Remember What Matters. Stay Private.*  
> **Baseline Commit:** `6218834` (`v1.4.1`, `versionCode = 5`)  
> **Working Branch:** `feat/recall-2.0`

---

## 1. Strategic Transformation Objective

Evolve Recall from a verified single-device screenshot & photo memory app (`v1.4.1`) into **Recall 2.0**—a crash-resilient, persistent-index, multimodal, multilingual, locally reasoning personal AI memory operating system—while **strictly preserving**:
- Zero `INTERNET`, `ACCESS_NETWORK_STATE`, and `USE_EXACT_ALARM` permissions.
- Backward-compatible non-destructive Room upgrades from `v1.4.0`/`v1.4.1` user data.
- Play-Store `< 60 MB` base `arm64-v8a` core download target (heavy/optional capabilities cleanly modularized and hardware-gated).
- Honest evidence-based engineering (no fabricated benchmarks, no mocks shipped as production).

---

## 2. Sequenced Roadmap (Phases 15–32)

| Phase | Domain | Core Objective | Key Prerequisites | Primary Exit Gate |
| :--- | :--- | :--- | :--- | :--- |
| **15** | **Baseline Audit** | Audit `v1.4.x`, explain PSS growth, record gaps & baseline numbers, establish architecture & plan docs | Clean repo `6218834` | Verified build + 5 `RECALL_2_*` docs committed |
| **16** | **Recall Core Infrastructure** | Unified `MemoryItem` abstraction, persistent versioned/atomic vector index engine, 9-stage durable ingestion state machine, LiteRT mutex, deferred startup | Phase 15 | Incremental vector persistence, crash-recovery & migration tests passing on device/emulator |
| **17** | **Recall Vision (Multimodal)** | Benchmark & qualify commercially licensed mobile CLIP/MobileCLIP-family encoders + layout-aware document chunking + visual-text fusion | Phase 16 | Benchmarked `Recall@10` / latency / thermal / license card before shipping |
| **18** | **Multilingual Intelligence** | Offline OCR script routing (Latin, Devanagari, Bengali candidate evaluation), multilingual embedding benchmark, Indian contextual normalization | Phase 16 | EN/HI/BN + Romanized + Indian currency/date regression suite passing |
| **19** | **Recall Intelligence (Local RAG)** | Bounded agentic RAG state machine, `LocalGenerationProvider` 3-tier fallback (`Essential/Enhanced/Advanced`), prompt-injection defense, clickable citations | Phases 16–18 | 0 unsupported factual claims & >=98% citation accuracy in QA regression |
| **20** | **Recall Brain (KG 3.0)** | Typed temporal knowledge graph (12 node types, 10 edge types), incremental neighborhood updates, viewport-culled Constellation 3.0 | Phases 16, 19 | Incremental update benchmark + zero false merges on financial/ID fixtures |
| **21** | **Recall Sentinel** | Proactive deadline/travel/warranty/refund detection, Daily Briefing, quiet hours & strict privacy filtering | Phases 16, 20 | Deterministic date & notification redaction tests passing |
| **22** | **Recall Finance** | Fixed-precision `BigDecimal`/minor-unit financial ledger, status classification, dedup guardrails, sanitized CSV export | Phases 16, 18 | 100% currency/amount exact-match + CSV formula-injection tests |
| **23** | **Universal Capture & Workspaces** | PDF multi-page ingestion, local URL bookmarks, manual notes, Recall Workspaces & Markdown/structured export | Phase 16 | Corrupt/malicious PDF handling + workspace-scoped RAG tests |
| **24** | **Time Machine & Personalization** | Unified 5-date timeline & bounded feedback personalization (transparent, toggleable, resettable) | Phases 16, 20, 23 | Constraints/privacy override invariance tests passing |
| **25** | **Privacy & Security 2.0** | Vaulted thumbnail/SQLite partition isolation, `LensDetail` dynamic `FLAG_SECURE`, encrypted SAF portability backups, lock cancellation | Phase 16 | Security & fuzz regression suite + backup restore rollback tests |
| **26** | **Adaptive Mobile AI Runtime** | Resource-aware inference scheduler (`Eco`/`Balanced`/`Performance`), thermal/battery/RAM policies, verified Model Registry | Phases 16–19 | Multi-tier fallback tests & startup/active PSS within targets |
| **27** | **Flagship UX 2.0** | Adaptive Command Center briefing, explainable Search 2.0, evidence-first conversational Ask, Constellation 3.0, Timeline, Workspaces | Phases 19–26 | Compose UI + TalkBack accessibility + adaptive foldable checks |
| **28** | **Scalability Qualification** | 100 -> 100,000-item synthetic datasets, Macrobenchmark startup/frame/PSS/latency/battery measurement | Phases 16–27 | Measured physical ARM64/reference device report against Section 28 targets |
| **29** | **ML Evaluation Lab** | Expand `ml-eval/` zero-leakage multimodal/multilingual splits, ablation studies, model cards | Phases 17–20 | Published Python + Kotlin evaluation report with failure analysis |
| **30** | **Quality Assurance** | Property-based, concurrency, Room migration, fuzz, security, and process-death recovery suites across API 26–36 | Phases 16–29 | Full multi-API matrix + mutation testing on deterministic extractors |
| **31** | **Observability & Diagnostics** | Privacy-safe Diagnostics Center (health, generations, sanitized report export, recovery actions, local kill switches) | Phases 16, 25, 26 | Verified PII scrubbing on exported diagnostic packets |
| **32** | **Release Engineering & Supply Chain** | Dependency verification/locking, SBOM, secret/vuln scan, 16 KB ELF, branding review (Microsoft Recall conflict check), Play rollout packet | All above | Reproducible signed release `.aab` + complete Play readiness packet |

---

## 3. Execution Discipline & Resumability Rules

- Work progresses strictly phase-by-phase on `feat/recall-2.0` with verified checkpoints committed per completed phase or cohesive sub-milestone.
- Every checkpoint updates `docs/PROGRESS.md`, `docs/PERFORMANCE.md`, and `docs/RECALL_2_RISK_REGISTER.md` with observed status tags (`Implemented`, `Unit-tested`, `Instrumentation-tested`, `Physically qualified`, `Blocked`, `Not implemented`).
- Heavy optional ML weights (e.g., generative LLM or CLIP-family weights if > Play core budget) are strictly decoupled via capability tiers and verified user-controlled distribution so the `< 60 MB` core offline app never regresses.
