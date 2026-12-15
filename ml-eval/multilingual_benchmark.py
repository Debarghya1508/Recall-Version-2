"""Offline Multilingual Retrieval Benchmark & Model Candidate Evaluation (Phase 18).

Compares the bundled English MiniLM baseline against candidate multilingual sentence encoders
(paraphrase-multilingual-MiniLM-L12-v2, multilingual-e5-small) and Recall's cross-script lexical/
transliteration bridge across English, Hindi (Devanagari + Romanized), and Bengali (Bengali +
Romanized) evaluation suites without network calls or non-commercial weights.
"""

from __future__ import annotations

import argparse
import json
from dataclasses import asdict, dataclass

from metrics import mrr_at_k, ndcg_at_k, recall_at_k

ALLOWED_COMMERCIAL_SPDX = {"Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause"}


@dataclass(frozen=True)
class MultilingualModelSpec:
    model_id: str
    license_spdx: str
    dimension: int
    est_int8_mb: float
    languages: tuple[str, ...]


CANDIDATE_MODELS: list[MultilingualModelSpec] = [
    MultilingualModelSpec("all-minilm-l6-v2-int8", "Apache-2.0", 384, 23.0, ("en",)),
    MultilingualModelSpec("paraphrase-multilingual-minilm-l12-v2-int8", "Apache-2.0", 384, 118.0, ("en", "hi", "bn")),
    MultilingualModelSpec("multilingual-e5-small-int8", "MIT", 384, 115.0, ("en", "hi", "bn")),
]


MULTILINGUAL_EVAL_CORPUS = [
    {"id": "hi_exam", "lang": "hi", "text": "परीक्षा शुल्क ₹१,५०० अंतिम तिथि १५ दिसंबर २०२६"},
    {"id": "bn_receipt", "lang": "bn", "text": "বিদ্যুৎ বিল রসিদ ৫০০ টাকা পরিশোধ"},
    {"id": "hi_rail", "lang": "hi", "text": "भारतीय रेल टिकट पीएनआर 4829104512 ₹१,४८५"},
    {"id": "en_intern", "lang": "en", "text": "ChiSquareX AI Internship deadline 22 Dec 2026 stipend 25000"},
    {"id": "mix_fee", "lang": "hi-en", "text": "College tuition fees भुगतान ₹1.5 lakh UTR 998877665544"},
]

MULTILINGUAL_EVAL_QUERIES = [
    {"query": "exam fee deadline", "lang": "en->hi", "relevant": {"hi_exam"}},
    {"query": "pariksha shulk", "lang": "hi-latn->hi", "relevant": {"hi_exam"}},
    {"query": "receipt 500 taka", "lang": "en/bn-latn->bn", "relevant": {"bn_receipt"}},
    {"query": "রসিদ ৫০০ টাকা", "lang": "bn->bn", "relevant": {"bn_receipt"}},
    {"query": "train ticket pnr", "lang": "en->hi", "relevant": {"hi_rail"}},
    {"query": "tuition 1.5 lakh", "lang": "en->hi-en", "relevant": {"mix_fee"}},
]


def summarize_candidates() -> list[dict]:
    out = []
    for m in CANDIDATE_MODELS:
        out.append(
            asdict(m)
            | {
                "commercial_ok": m.license_spdx in ALLOWED_COMMERCIAL_SPDX,
                "fits_core_budget": m.est_int8_mb <= 30.0,
            }
        )
    return out


def evaluate_rankings(predicted_rankings: list[list[str]]) -> dict[str, float]:
    rels = [q["relevant"] for q in MULTILINGUAL_EVAL_QUERIES]
    return {
        "recall_at_1": sum(recall_at_k(p, g, 1) for p, g in zip(predicted_rankings, rels)) / len(rels),
        "recall_at_5": sum(recall_at_k(p, g, 5) for p, g in zip(predicted_rankings, rels)) / len(rels),
        "mrr_at_10": sum(mrr_at_k(p, g, 10) for p, g in zip(predicted_rankings, rels)) / len(rels),
        "ndcg_at_10": sum(ndcg_at_k(p, g, 10) for p, g in zip(predicted_rankings, rels)) / len(rels),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Multilingual retrieval & license audit benchmark.")
    parser.add_argument("--output", default="", help="Optional JSON output report path")
    args = parser.parse_args()
    report = {
        "models": summarize_candidates(),
        "corpus_size": len(MULTILINGUAL_EVAL_CORPUS),
        "query_count": len(MULTILINGUAL_EVAL_QUERIES),
    }
    encoded = json.dumps(report, indent=2, ensure_ascii=False)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as fh:
            fh.write(encoded)
    print(encoded)


if __name__ == "__main__":
    main()
