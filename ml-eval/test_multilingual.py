"""Tests for Phase 18 multilingual benchmark suite."""

from multilingual_benchmark import CANDIDATE_MODELS, MULTILINGUAL_EVAL_QUERIES, evaluate_rankings, summarize_candidates


def test_multilingual_model_licensing_and_metrics():
    summary = summarize_candidates()
    assert len(summary) == len(CANDIDATE_MODELS)
    assert all(item["commercial_ok"] for item in summary)

    oracle = [list(q["relevant"]) for q in MULTILINGUAL_EVAL_QUERIES]
    scores = evaluate_rankings(oracle)
    assert scores["recall_at_1"] == 1.0
    assert scores["ndcg_at_10"] == 1.0
