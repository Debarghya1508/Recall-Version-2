# Recall Offline AI/ML Evaluation Harness (`ml-eval`)

Reproducible offline research benchmark suite aligned with [docs/AI_ML_SPEC.md](../docs/AI_ML_SPEC.md) §9.

## Methodology & Anti-Leakage Guarantees
1. **Template-Grouped 60 / 20 / 20 Splits (`dataset_builder.py`):**
   - Synthetic screenshots are generated with explicit `template_id` provenance across all 12 Recall categories (including Devanagari/Hinglish notices, code snippets, travel itineraries, UPI receipts, internships, and paired near-duplicate crops / template-identical distinct payment receipts).
   - Splits (`60% train`, `20% validation`, `20% held-out test`) partition strictly by `template_id`, ensuring zero template leakage between tuning/validation and held-out test evaluation.
2. **5 Retrieval Baselines Compared (`evaluate_pipeline.py`):**
   - `1_exact_keyword`
   - `2_bm25_lexical`
   - `3_dense_semantic`
   - `4_hybrid_rrf`
   - `5_hybrid_rrf_entity_rerank` (Recall architecture)
3. **Metrics:**
   - Retrieval: `Recall@1`, `Recall@5`, `Recall@10`, `Precision@5`, `MRR@10`, `nDCG@10`
   - OCR: `CER` (Character Error Rate), `WER` (Word Error Rate)
   - Entities: Per-entity & macro `Precision`, `Recall`, `F1`
   - Classification: Per-class & `Macro F1`
   - Recall Clean: Duplicate `Accuracy`, `Precision`, and `Template Receipt False-Positive Rate`

## Running Outside Sandboxed Environment (`ENV-002`)
```bash
cd ml-eval
python -m venv .venv
.venv\Scripts\activate
pip install -r requirements.txt
pytest -v
python evaluate_pipeline.py --n-docs 600 --output report.json
```
