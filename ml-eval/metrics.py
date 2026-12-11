"""Information Retrieval, OCR CER/WER, Classification Macro-F1 & Duplicate metrics."""

from __future__ import annotations

import math
from typing import Dict, Iterable, List, Sequence, Set


def recall_at_k(ranked_ids: Sequence[str], relevant_ids: Set[str], k: int) -> float:
    if not relevant_ids:
        return 0.0
    hits = len(set(ranked_ids[:k]) & relevant_ids)
    return hits / float(len(relevant_ids))


def precision_at_k(ranked_ids: Sequence[str], relevant_ids: Set[str], k: int) -> float:
    if k <= 0:
        return 0.0
    top_k = ranked_ids[:k]
    if not top_k:
        return 0.0
    return sum(1 for item_id in top_k if item_id in relevant_ids) / float(k)


def mrr_at_k(ranked_ids: Sequence[str], relevant_ids: Set[str], k: int = 10) -> float:
    for idx, item_id in enumerate(ranked_ids[:k], start=1):
        if item_id in relevant_ids:
            return 1.0 / float(idx)
    return 0.0


def ndcg_at_k(ranked_ids: Sequence[str], relevant_ids: Set[str], k: int = 10) -> float:
    if not relevant_ids:
        return 0.0
    dcg = 0.0
    for idx, item_id in enumerate(ranked_ids[:k], start=1):
        if item_id in relevant_ids:
            dcg += 1.0 / math.log2(idx + 1.0)
    ideal_hits = min(len(relevant_ids), k)
    idcg = sum(1.0 / math.log2(idx + 1.0) for idx in range(1, ideal_hits + 1))
    return (dcg / idcg) if idcg > 0.0 else 0.0


def levenshtein_distance(seq_a: Sequence, seq_b: Sequence) -> int:
    len_a, len_b = len(seq_a), len(seq_b)
    if len_a == 0:
        return len_b
    if len_b == 0:
        return len_a
    dp = list(range(len_b + 1))
    for i, item_a in enumerate(seq_a, start=1):
        prev = dp[0]
        dp[0] = i
        for j, item_b in enumerate(seq_b, start=1):
            temp = dp[j]
            cost = 0 if item_a == item_b else 1
            dp[j] = min(dp[j] + 1, dp[j - 1] + 1, prev + cost)
            prev = temp
    return dp[len_b]


def character_error_rate(reference: str, hypothesis: str) -> float:
    if not reference:
        return 0.0 if not hypothesis else 1.0
    return levenshtein_distance(list(reference), list(hypothesis)) / float(len(reference))


def word_error_rate(reference: str, hypothesis: str) -> float:
    ref_words = reference.split()
    hyp_words = hypothesis.split()
    if not ref_words:
        return 0.0 if not hyp_words else 1.0
    return levenshtein_distance(ref_words, hyp_words) / float(len(ref_words))


def prf1(predicted: Iterable[str], gold: Iterable[str]) -> Dict[str, float]:
    pred_set = set(predicted)
    gold_set = set(gold)
    tp = len(pred_set & gold_set)
    precision = tp / float(len(pred_set)) if pred_set else (1.0 if not gold_set else 0.0)
    recall = tp / float(len(gold_set)) if gold_set else 1.0
    f1 = (2 * precision * recall / (precision + recall)) if (precision + recall) > 0.0 else 0.0
    return {"precision": precision, "recall": recall, "f1": f1}


def macro_f1(y_true: List[str], y_pred: List[str], labels: Sequence[str]) -> float:
    f1s: List[float] = []
    for label in labels:
        tp = sum(1 for t, p in zip(y_true, y_pred) if t == label and p == label)
        fp = sum(1 for t, p in zip(y_true, y_pred) if t != label and p == label)
        fn = sum(1 for t, p in zip(y_true, y_pred) if t == label and p != label)
        denom = 2 * tp + fp + fn
        f1s.append((2.0 * tp / denom) if denom > 0 else 0.0)
    return sum(f1s) / float(len(f1s)) if f1s else 0.0
