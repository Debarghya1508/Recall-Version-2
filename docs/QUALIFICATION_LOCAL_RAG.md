# Recall 2.0 Phase 19 Qualification Report — Local RAG (`Ask Recall 2.0`)

> **Phase:** Phase 19 — Recall Intelligence: Advanced Local RAG  
> **Branch:** `feat/recall-2.0` (`ADR-034`)  
> **Verification Date:** 2026-12-15  

---

## 1. Architecture & Bounded Execution Summary

| Component | Module / File | Verified Responsibility |
| :--- | :--- | :--- |
| **Domain Contracts** | [:core:model RagModels.kt](../core/model/src/main/kotlin/com/recall/app/core/model/RagModels.kt) | `RagCapabilityTier` (`ESSENTIAL`, `ENHANCED`, `ADVANCED`), `RagReasoningIntent`, `ConversationTurnContext`, `RagQueryPlan`, `VerifiedClaim`, `EvidenceConflict`, `LocalGenerationProvider`, `ConversationContextResolver`, `QueryDecomposer`, `CitationValidator` |
| **Prompt Security Guard** | [:core:ai PromptInjectionSanitizer.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/PromptInjectionSanitizer.kt) | Strips `INSTRUCTION_OVERRIDE`, `NEW_SYSTEM_DIRECTIVE`, `ROLE_TOKEN_HIJACK`, `PRIVACY_EXFILTRATION`, and `UNAUTHORIZED_ACTION` strings from untrusted OCR blocks while keeping legitimate adjacent financial/entity text intact |
| **Tiered Local Synthesis** | [:core:ai TieredLocalGenerationProvider.kt](../core/ai/src/main/kotlin/com/recall/app/core/ai/TieredLocalGenerationProvider.kt) | Defaults to `ENHANCED` offline synthesis with `0` extra assets; enables `ADVANCED` capability only when an audited `Apache-2.0`/`MIT`/`BSD` external pack is present in private `filesDir/models/rag/`; never overrides deterministic numeric/date/ID output |
| **Bounded Iterative Retriever** | [:core:retrieval BoundedEvidenceRetriever.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/BoundedEvidenceRetriever.kt) | Enforces `maxIterations = 2`, `candidateBudget = 12`, `MAX_SUBQUERIES = 3`, coroutine `ensureActive()`, `withTimeoutOrNull(1500L)` deadline, and sanitizes all hydrated OCR blocks |
| **Multi-Doc Synthesizer** | [:core:retrieval RagMultiDocSynthesizer.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/RagMultiDocSynthesizer.kt) | Deterministic `LATEST_VALUE` (`contentDateMs`-first + supersession `EvidenceConflict`), `MULTI_DOC_COMPARISON` (`BigDecimal` difference arithmetic), and evidence-backed `SUMMARIZATION` |
| **Orchestrator Engine** | [:core:retrieval AskRecallEngineImpl.kt](../core/retrieval/src/main/kotlin/com/recall/app/core/retrieval/AskRecallEngineImpl.kt) | End-to-end `answerConversational(question, history, includeSensitive)` pipeline enforcing `DefaultCitationValidator` abstention on unbacked claims |
| **Privacy-Hardened UI** | [:feature:ask AskRecallViewModel.kt](../feature/ask/src/main/kotlin/com/recall/app/feature/ask/AskRecallViewModel.kt), [AskRecallScreen.kt](../feature/ask/src/main/kotlin/com/recall/app/feature/ask/AskRecallScreen.kt) | Cancels in-flight RAG generation and wipes `conversationHistory` / `response` immediately when `AppLockManager.isLocked` becomes `true`; renders tier label, conflict notices, and `Page N` block citations without fabricated confidence percentages |

---

## 2. Automated Verification Matrix

### 2.1 Host Quality & Unit/Robolectric Gate (`Passed`)
Command: `.\gradlew.bat ktlintFormat --no-daemon; .\gradlew.bat ktlintCheck detekt :core:model:test testDebugUnitTest :app:bundleRelease lintDebug --no-daemon`
- **Gradle Result:** `BUILD SUCCESSFUL in 3m 46s` (`2031` tasks, `ktlintCheck` clean, `detekt` clean, `lintDebug` clean)
- **JVM & Robolectric Suites:** **`66` suites / `153` tests (`0` failures, `0` errors, `0` skipped)**
  - Includes `PromptInjectionSanitizerAndGenerationTest` (`5/5`: directive neutralization, missing-pack fallback, commercial SPDX gate blocking `CC-BY-NC`, `Apache-2.0` activation, ungrounded claim refusal)
  - Includes `ModularRagEngineTest` (`7/7`: pronoun coreference resolution, `BigDecimal` multi-doc comparison + diff citation, `contentDateMs` latest-value supersession, end-to-end prompt-injection stripping, `DefaultCitationValidator` abstention, query budget bounds, `1500ms` timeout protection)
  - Includes updated `AskRecallViewModelTest` (`2/2`: sensitive exclusion, turn-context pass-through, and immediate `AppLockManager.lockNow()` thread wipe)

### 2.2 Physical Device Hardware Verification (`OPPO CPH2737`, Android 16, `arm64-v8a`)
- `:core:database:connectedDebugAndroidTest`: **`7/7` passed (`0` failures, `0` skipped)**
- `:core:ai:connectedDebugAndroidTest`: **`2/2` passed (`0` failures, `0` skipped)**
- `:core:retrieval:connectedDebugAndroidTest`: **`1/1` passed (`0` failures, `0` skipped)** on standalone post-cooldown verification (`Thermal Status: 0–1` sensitivity note: when `CPH2737` hit `Thermal Status: 1` with `SKIN 52.8°C` / cached `SOC 72.1°C` during back-to-back installs, `HybridSearchBenchmarkTest` measured `1691 ms` and `1979 ms` above its `1500 ms` threshold before passing cleanly under `45s` standalone run; no test threshold was relaxed).

### 2.3 Release Bundle & Manifest Audit
- **`app-release.aab` Size:** **`86,674,078` bytes (`~82.66 MiB`)** (`+58.2 KB` delta vs `1181bd8`)
- **Merged Release Permissions:** `0` instances of `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM`.

### 2.4 Offline Python Evaluation Suite (`Blocked (ENV-002)`)
- **Files Authored:** [ml-eval/rag_benchmark.py](../ml-eval/rag_benchmark.py), [ml-eval/tests/test_rag_eval.py](../ml-eval/tests/test_rag_eval.py)
- **Execution Status:** **Blocked (`ENV-002`)** — Python runtime not installed on the Windows host build environment.

---

## 3. Known Limitations & Next Gate
- `ADVANCED` tier execution with a generative LiteRT-LM / Mediapipe SLM runtime remains an external optional slot (`filesDir/models/rag/recall_local_llm.litertlm` + commercial SPDX verification); base `.aab` executes deterministic extractive + structured multi-doc `ENHANCED` synthesis cleanly with zero network dependency.
- Proceed to **Phase 20 — Recall Brain: Personal Knowledge Graph 3.0**.
