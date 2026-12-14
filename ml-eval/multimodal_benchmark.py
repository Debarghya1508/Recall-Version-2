"""Offline Multimodal Vision-Language Candidate Benchmark & Conversion Gate (Phase 17).

Evaluates candidate CLIP-family dual encoders (e.g. SigLIP-base-patch16-224, MobileCLIP-S0) against
Recall's v1.4 label+color heuristic, checking commercial redistribution licenses, preprocessing parity,
INT8 quantization fidelity, and isolated visual semantic retrieval metrics before LiteRT bundling.
"""

from __future__ import annotations

import argparse
import json
import math
from dataclasses import asdict, dataclass
from typing import Iterable, Sequence

from metrics import recall_at_k, mrr_at_k, ndcg_at_k

ALLOWED_COMMERCIAL_LICENSES = {"Apache-2.0", "MIT", "BSD-3-Clause", "BSD-2-Clause"}


@dataclass(frozen=True)
class VisionModelCandidate:
    model_id: str
    license_spdx: str
    dim: int
    image_size_px: int
    est_int8_bundle_mb: float
    supports_commercial: bool


CANDIDATE_REGISTRY: list[VisionModelCandidate] = [
    VisionModelCandidate(
        model_id="siglip-base-patch16-224-int8",
        license_spdx="Apache-2.0",
        dim=768,
        image_size_px=224,
        est_int8_bundle_mb=165.0,
        supports_commercial=True,
    ),
    VisionModelCandidate(
        model_id="mobileclip-s0-int8",
        license_spdx="Apple-AML",
        dim=512,
        image_size_px=256,
        est_int8_bundle_mb=98.0,
        supports_commercial=False,
    ),
]


def is_commercial_eligible(candidate: VisionModelCandidate, max_core_aab_addition_mb: float = 60.0) -> dict:
    license_ok = candidate.license_spdx in ALLOWED_COMMERCIAL_LICENSES and candidate.supports_commercial
    fits_core_aab = candidate.est_int8_bundle_mb <= max_core_aab_addition_mb
    return {
        "model_id": candidate.model_id,
        "license_ok": license_ok,
        "fits_core_aab": fits_core_aab,
        "delivery_mode": "CORE_AAB" if (license_ok and fits_core_aab) else ("OPTIONAL_PACK" if license_ok else "PROHIBITED"),
    }


def preprocess_rgb_norm(pixel_rgb: Sequence[int]) -> tuple[float, float, float]:
    """Matches Kotlin VisionPreprocessor (`mean = 0.5, std = 0.5 -> [-1, 1]`)."""
    return tuple((c / 255.0 - 0.5) / 0.5 for c in pixel_rgb)  # type: ignore[return-value]


def l2_normalize(vec: Sequence[float]) -> list[float]:
    norm = math.sqrt(sum(v * v for v in vec))
    if norm <= 1e-12:
        return list(vec)
    return [v / norm for v in vec]


def quantize_int8_cosine(fp32_a: Sequence[float], fp32_b: Sequence[float]) -> tuple[float, float]:
    a = l2_normalize(fp32_a)
    b = l2_normalize(fp32_b)
    fp_cos = sum(x * y for x, y in zip(a, b))

    def quant(v: Sequence[float]) -> tuple[list[int], float]:
        max_abs = max((abs(x) for x in v), default=1.0)
        scale = max_abs / 127.0 if max_abs > 1e-8 else 1.0
        q = [max(-127, min(127, round(x / scale))) for x in v]
        return q, scale

    qa, sa = quant(a)
    qb, sb = quant(b)
    q_cos = sum(x * y for x, y in zip(qa, qb)) * sa * sb
    return fp_cos, q_cos


def evaluate_visual_queries(
    ranked_lists: Iterable[Sequence[str]],
    relevant_sets: Iterable[set[str]],
) -> dict[str, float]:
    rankings = list(ranked_lists)
    relevants = list(relevant_sets)
    return {
        "recall_at_5": sum(recall_at_k(r, g, 5) for r, g in zip(rankings, relevants)) / max(1, len(rankings)),
        "recall_at_10": sum(recall_at_k(r, g, 10) for r, g in zip(rankings, relevants)) / max(1, len(rankings)),
        "mrr_at_10": sum(mrr_at_k(r, g, 10) for r, g in zip(rankings, relevants)) / max(1, len(rankings)),
        "ndcg_at_10": sum(ndcg_at_k(r, g, 10) for r, g in zip(rankings, relevants)) / max(1, len(rankings)),
    }


def main() -> None:
    parser = argparse.ArgumentParser(description="Audit and benchmark Phase 17 multimodal vision models.")
    parser.add_argument("--output", default="", help="Optional JSON report path")
    args = parser.parse_args()

    report = {
        "candidates": [asdict(c) | is_commercial_eligible(c) for c in CANDIDATE_REGISTRY],
    }
    encoded = json.dumps(report, indent=2)
    if args.output:
        with open(args.output, "w", encoding="utf-8") as fh:
            fh.write(encoded)
    print(encoded)


if __name__ == "__main__":
    main()
