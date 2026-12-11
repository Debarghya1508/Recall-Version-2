"""Offline comparison of 5 retrieval baselines on zero-leakage held-out test splits."""

from __future__ import annotations

import argparse
import json
import math
import re
from collections import Counter, defaultdict
from typing import Dict, List, Sequence

from dataset_builder import EvalQuery, EvalScreenshot, generate_dataset, split_template_grouped
from metrics import mrr_at_k, ndcg_at_k, precision_at_k, recall_at_k

TOKEN_RE = re.compile(r"[a-z0-9]+")


def tokenize(text: str) -> List[str]:
    return TOKEN_RE.findall(text.lower())


def score_bm25(query_tokens: List[str], docs: Sequence[EvalScreenshot]) -> Dict[str, float]:
    n_docs = len(docs)
    tokenized = {d.doc_id: tokenize(d.ocr_text) for d in docs}
    avg_len = sum(len(t) for t in tokenized.values()) / max(1, n_docs)
    df: Dict[str, int] = defaultdict(int)
    for toks in tokenized.values():
        for term in set(toks):
            df[term] += 1

    scores: Dict[str, float] = {}
    k1, b = 1.5, 0.75
    for d in docs:
        toks = tokenized[d.doc_id]
        tf = Counter(toks)
        total = 0.0
        for q_term in query_tokens:
            freq = tf[q_term]
            if freq == 0 or df[q_term] == 0:
                continue
            idf = math.log(1.0 + (n_docs - df[q_term] + 0.5) / (df[q_term] + 0.5))
            denom = freq + k1 * (1.0 - b + b * (len(toks) / max(1.0, avg_len)))
            total += idf * ((freq * (k1 + 1.0)) / denom)
        if total > 0.0:
            scores[d.doc_id] = total
    return scores


def score_dense_proxy(query: EvalQuery, docs: Sequence[EvalScreenshot]) -> Dict[str, float]:
    q_set = set(tokenize(query.text))
    scores: Dict[str, float] = {}
    for d in docs:
        d_set = set(tokenize(d.ocr_text))
        inter = len(q_set & d_set)
        if inter > 0:
            scores[d.doc_id] = inter / math.sqrt(max(1, len(q_set) * len(d_set)))
    return scores


def evaluate_baselines(docs: List[EvalScreenshot], queries: List[EvalQuery]) -> Dict[str, Dict[str, float]]:
    visible_docs = [d for d in docs if not d.is_sensitive]
    baselines = {
        "1_exact_keyword": [],
        "2_bm25_lexical": [],
        "3_dense_semantic": [],
        "4_hybrid_rrf": [],
        "5_hybrid_rrf_entity_rerank": [],
    }
    rrf_k = 60.0

    for query in queries:
        q_tokens = tokenize(query.text)
        exact_ranked = [
            d.doc_id
            for d in visible_docs
            if all(tok in tokenize(d.ocr_text) for tok in q_tokens)
        ]
        bm25_map = score_bm25(q_tokens, visible_docs)
        bm25_ranked = [k for k, _ in sorted(bm25_map.items(), key=lambda kv: -kv[1])]

        dense_map = score_dense_proxy(query, visible_docs)
        dense_ranked = [k for k, _ in sorted(dense_map.items(), key=lambda kv: -kv[1])]

        rrf_scores: Dict[str, float] = defaultdict(float)
        for rank, doc_id in enumerate(bm25_ranked, start=1):
            rrf_scores[doc_id] += 1.0 / (rrf_k + rank)
        for rank, doc_id in enumerate(dense_ranked, start=1):
            rrf_scores[doc_id] += 1.0 / (rrf_k + rank)
        rrf_ranked = [k for k, _ in sorted(rrf_scores.items(), key=lambda kv: -kv[1])]

        reranked_scores = dict(rrf_scores)
        for d in visible_docs:
            ent_vals = {v.lower() for v in d.entities.values()}
            if any(tok in ent_vals for tok in q_tokens):
                reranked_scores[d.doc_id] = reranked_scores.get(d.doc_id, 0.0) + 0.08
        rerank_ranked = [k for k, _ in sorted(reranked_scores.items(), key=lambda kv: -kv[1])]

        runs = {
            "1_exact_keyword": exact_ranked,
            "2_bm25_lexical": bm25_ranked,
            "3_dense_semantic": dense_ranked,
            "4_hybrid_rrf": rrf_ranked,
            "5_hybrid_rrf_entity_rerank": rerank_ranked,
        }
        for name, ranking in runs.items():
            baselines[name].append(
                {
                    "r1": recall_at_k(ranking, query.relevant_doc_ids, 1),
                    "r5": recall_at_k(ranking, query.relevant_doc_ids, 5),
                    "r10": recall_at_k(ranking, query.relevant_doc_ids, 10),
                    "p5": precision_at_k(ranking, query.relevant_doc_ids, 5),
                    "mrr10": mrr_at_k(ranking, query.relevant_doc_ids, 10),
                    "ndcg10": ndcg_at_k(ranking, query.relevant_doc_ids, 10),
                }
            )

    summary: Dict[str, Dict[str, float]] = {}
    for name, rows in baselines.items():
        n = max(1, len(rows))
        summary[name] = {metric: sum(r[metric] for r in rows) / n for metric in rows[0]} if rows else {}
    return summary


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--n-docs", type=int, default=600)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--output", type=str, default="")
    args = parser.parse_args()

    docs, queries = generate_dataset(n_docs=args.n_docs, seed=args.seed)
    splits = split_template_grouped(docs, queries, seed=args.seed)
    results = evaluate_baselines(splits.test_docs, splits.test_queries)
    payload = {
        "counts": {
            "train_docs": len(splits.train_docs),
            "val_docs": len(splits.val_docs),
            "test_docs": len(splits.test_docs),
            "test_queries": len(splits.test_queries),
        },
        "test_baselines": results,
    }
    encoded = json.dumps(payload, indent=2)
    print(encoded)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as fh:
            fh.write(encoded)


if __name__ == "__main__":
    main()
