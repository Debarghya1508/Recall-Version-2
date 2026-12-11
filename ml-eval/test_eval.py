"""Verification tests ensuring zero template leakage and metric correctness."""

from dataset_builder import generate_dataset, split_template_grouped
from evaluate_pipeline import evaluate_baselines
from metrics import character_error_rate, macro_f1, mrr_at_k, ndcg_at_k, recall_at_k, word_error_rate


def test_template_grouped_split_has_zero_template_leakage() -> None:
    docs, queries = generate_dataset(n_docs=300, seed=7)
    splits = split_template_grouped(docs, queries, seed=7)
    train_t = {d.template_id for d in splits.train_docs}
    val_t = {d.template_id for d in splits.val_docs}
    test_t = {d.template_id for d in splits.test_docs}
    assert train_t.isdisjoint(val_t)
    assert train_t.isdisjoint(test_t)
    assert val_t.isdisjoint(test_t)
    assert len(splits.test_docs) > 0
    assert len(splits.test_queries) > 0


def test_ir_and_ocr_metrics() -> None:
    assert recall_at_k(["a", "b", "c"], {"b"}, 5) == 1.0
    assert mrr_at_k(["x", "b"], {"b"}, 10) == 0.5
    assert ndcg_at_k(["b"], {"b"}, 10) == 1.0
    assert character_error_rate("IRCTC PNR", "IRCTC PNR") == 0.0
    assert word_error_rate("hello world", "hello earth") == 0.5
    assert macro_f1(["A", "B"], ["A", "B"], ["A", "B"]) == 1.0


def test_hybrid_entity_rerank_outperforms_or_matches_exact() -> None:
    docs, queries = generate_dataset(n_docs=300, seed=11)
    splits = split_template_grouped(docs, queries, seed=11)
    res = evaluate_baselines(splits.test_docs, splits.test_queries)
    assert res["5_hybrid_rrf_entity_rerank"]["mrr10"] >= res["1_exact_keyword"]["mrr10"]
