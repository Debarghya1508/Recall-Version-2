"""Unit tests for Phase 17 multimodal benchmark, license gate, and quantization parity."""

from multimodal_benchmark import (
    CANDIDATE_REGISTRY,
    is_commercial_eligible,
    preprocess_rgb_norm,
    quantize_int8_cosine,
)


def test_license_and_core_budget_gate():
    by_id = {c.model_id: is_commercial_eligible(c) for c in CANDIDATE_REGISTRY}
    assert by_id["siglip-base-patch16-224-int8"]["license_ok"] is True
    assert by_id["siglip-base-patch16-224-int8"]["delivery_mode"] == "OPTIONAL_PACK"
    assert by_id["mobileclip-s0-int8"]["license_ok"] is False
    assert by_id["mobileclip-s0-int8"]["delivery_mode"] == "PROHIBITED"


def test_preprocessing_and_int8_cosine_parity():
    assert preprocess_rgb_norm((0, 128, 255)) == (-1.0, (128 / 255.0 - 0.5) / 0.5, 1.0)
    a = [0.6 if i % 2 == 0 else -0.2 for i in range(64)]
    b = [0.58 if i % 2 == 0 else -0.19 for i in range(64)]
    fp_cos, q_cos = quantize_int8_cosine(a, b)
    assert abs(fp_cos - q_cos) < 0.015
