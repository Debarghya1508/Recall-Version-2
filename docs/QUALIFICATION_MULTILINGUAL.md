# Recall 2.0 Qualification Report — Multilingual Intelligence Engine (Phase 18)

> **Scope:** Phase 18 deliverables (`ADR-033`): Script routing (`LATIN`, `DEVANAGARI`, `BENGALI` SPI), `\p{M}` Indic combining-mark tokenization fix, regional numeral conversion, Devanagari/Bengali-to-Roman phonetic transliteration & bidirectional bilingual domain bridge, Indian lakh/crore/month/slash-date disambiguation, and `ml-eval/multilingual_benchmark.py`.  
> **Qualification Date:** 2026-12-15  
> **Reference Hardware:** Physical `OPPO CPH2737` (Android 16, `arm64-v8a`) + Host JVM (Windows 11, Temurin JDK 21)

---

## 1. Qualification Status Matrix

| Component / Capability | Highest Verified Status | Evidence Summary |
| :--- | :--- | :--- |
| **Script Detection & Explicit Capability Table (`ScriptOcrRouter`)** | **Unit-Tested** | `MultilingualAndIndianNormalizerTest`: mixed `LATIN`/`DEVANAGARI`/`BENGALI` tagging; explicit `UNSUPPORTED_BY_DEFAULT` for bundled Bengali bitmap OCR |
| **Indian Numerals, Lakh/Crore/Hazaar & Regional Months (`RegexContextualEntityExtractor`)** | **Unit-Tested** | Extracts `₹१,५०,०००` -> `INR:150000`, `₹2.5 crore`, `৫০০ টাকা`, `१५ दिसंबर २०२६` & `১৫ ডিসেম্বর ২০২৬` -> `2026-12-15` with unmodified `rawValue` |
| **Ambiguous Slash-Date Disambiguation (`05/06/2026` vs `22/12/2026`)** | **Unit-Tested** | Assigns `ConfidenceLevel.MEDIUM` (`isAmbiguous = true`) when both parts `<= 12`, `HIGH` when unambiguous |
| **Cross-Script & Romanized BM25 / Query Expansion (`QueryParser` + `LexicalScorer`)** | **Unit-Tested** | `MultilingualRetrievalTest`: English `"exam receipt 500"` & Romanized `"pariksha"` retrieve Bengali & Devanagari documents cleanly; `"above 1.5 lakh"` parses `150,000.0` |
| **On-Device Database, LiteRT & Hybrid Search Regression Gate** | **Physically Qualified** | `10/10` instrumentation tests passed on `CPH2737` (`:core:database` `7/7`, `:core:ai` `2/2`, `:core:retrieval` `1/1`) |
| **Neural Multilingual Embedding Benchmark (`multilingual-e5-small` / `ml-eval/`)** | **Blocked (`ENV-002`)** | `ml-eval/multilingual_benchmark.py` & `test_multilingual.py` implemented; host Python runtime unavailable and 115+ MB model excluded from core `< 60 MB` AAB |
| **Bengali Pixel Bitmap OCR Recognizer** | **Provisionable SPI (`UNSUPPORTED_BY_DEFAULT`)** | `OptionalScriptRecognizer` SPI + `NoOpBengaliOcrFallback` ready for an audited external Apache-2.0 pack without degrading core AAB size |

---

## 2. Integrity & Privacy Audit

- **Raw Value Preservation:** Original Devanagari/Bengali digits, currency strings (`₹१,५०,०००`, `৫০০ টাকা`), and date strings are sliced verbatim into `ExtractedEntity.rawValue` while canonical numeric/ISO forms populate `normalizedValue`, `numericValue`, and `epochMs`.
- **Bundle Footprint:** `app-release.aab` = `86,615,868` bytes (`+10.6 KB` vs Phase 17); **0** `INTERNET`, `ACCESS_NETWORK_STATE`, or `USE_EXACT_ALARM` permissions.
