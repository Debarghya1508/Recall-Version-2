"""Template-grouped synthetic dataset generator with zero train/val/test leakage."""

from __future__ import annotations

import dataclasses
import random
from typing import Dict, List, Set, Tuple

CATEGORIES = [
    "PAYMENTS_FINANCE",
    "TRAVEL",
    "EDUCATION",
    "CAREER_INTERNSHIPS",
    "SHOPPING",
    "FOOD_RECIPES",
    "PROGRAMMING_CODE",
    "DOCUMENTS",
    "CONVERSATIONS",
    "ENTERTAINMENT",
    "SENSITIVE_INFO",
    "MISCELLANEOUS",
]


@dataclasses.dataclass(frozen=True)
class EvalScreenshot:
    doc_id: str
    template_id: str
    category: str
    ocr_text: str
    entities: Dict[str, str]
    captured_day_offset: int
    dhash: int
    phash: int
    is_sensitive: bool = False


@dataclasses.dataclass(frozen=True)
class EvalQuery:
    query_id: str
    text: str
    query_type: str  # exact_id | conceptual | temporal | numerical | multi_constraint | ambiguous
    relevant_doc_ids: Set[str]
    expected_entities: Dict[str, str]


@dataclasses.dataclass(frozen=True)
class DatasetSplits:
    train_docs: List[EvalScreenshot]
    val_docs: List[EvalScreenshot]
    test_docs: List[EvalScreenshot]
    train_queries: List[EvalQuery]
    val_queries: List[EvalQuery]
    test_queries: List[EvalQuery]


def generate_dataset(n_docs: int = 600, seed: int = 42) -> Tuple[List[EvalScreenshot], List[EvalQuery]]:
    rng = random.Random(seed)
    docs: List[EvalScreenshot] = []
    queries: List[EvalQuery] = []

    merchants = ["IRCTC", "IndiGo", "Swiggy", "Amazon", "ChiSquareX", "BlueDart", "Delhi Metro"]
    cities = ["Shimla", "Bengaluru", "Mumbai", "Jaipur", "Hyderabad", "Kochi"]

    for i in range(n_docs):
        cat = CATEGORIES[i % len(CATEGORIES)]
        template_id = f"tpl_{cat.lower()}_{i % 24}"
        doc_id = f"doc_{i:04d}"
        merchant = merchants[i % len(merchants)]
        city = cities[i % len(cities)]
        day = rng.randint(0, 60)

        if cat == "TRAVEL":
            pnr = f"{4829100000 + i}"
            fare = 1200 + (i % 15) * 150
            text = f"Booking {merchant} PNR {pnr} New Delhi to {city} Total Fare Rs {fare} Depart 18 Dec 2026"
            entities = {"PNR": pnr, "AMOUNT": str(fare), "ORG": merchant}
            if i % 6 == 0:
                queries.append(
                    EvalQuery(f"q_pnr_{i}", f"PNR {pnr}", "exact_id", {doc_id}, {"PNR": pnr})
                )
        elif cat == "PAYMENTS_FINANCE":
            txn = f"UTR432980{i:04d}"
            amt = 250 + (i % 12) * 100
            text = f"UPI Payment Paid to {merchant} amount Rs {amt} Txn ID {txn} okicici"
            entities = {"TXN_ID": txn, "AMOUNT": str(amt), "UPI_ID": f"pay{i}@okicici"}
            if i % 8 == 1:
                queries.append(
                    EvalQuery(
                        f"q_amt_{i}",
                        f"UPI payment {amt} rupees {merchant}",
                        "numerical",
                        {doc_id},
                        {"AMOUNT": str(amt)},
                    )
                )
        elif cat == "CAREER_INTERNSHIPS":
            text = f"{merchant} AI Internship {city} apply by 22 Dec 2026 stipend Rs 35000"
            entities = {"DEADLINE": "22 Dec 2026", "AMOUNT": "35000", "ORG": merchant}
            if i % 9 == 2:
                queries.append(
                    EvalQuery(f"q_career_{i}", f"{merchant} AI internship December deadline", "multi_constraint", {doc_id}, {})
                )
        elif cat == "PROGRAMMING_CODE":
            text = f"def binary_search_{i}(arr, target): return mid # algorithm snippet in python"
            entities = {}
        elif cat == "SENSITIVE_INFO":
            text = f"One Time Password OTP {100000 + i} for netbanking PAN ABCDE1234F"
            entities = {}
        else:
            text = f"{cat.replace('_', ' ')} reference note {merchant} {city} order #{1000 + i}"
            entities = {"ORG": merchant}

        docs.append(
            EvalScreenshot(
                doc_id=doc_id,
                template_id=template_id,
                category=cat,
                ocr_text=text,
                entities=entities,
                captured_day_offset=day,
                dhash=0x1000000000000000L + (i // 24) * 1000 + (i % 4),
                phash=0x2000000000000000L + (i // 24) * 1000 + (i % 4),
                is_sensitive=(cat == "SENSITIVE_INFO"),
            )
        )

    return docs, queries


def split_template_grouped(
    docs: List[EvalScreenshot],
    queries: List[EvalQuery],
    seed: int = 42,
) -> DatasetSplits:
    """Partitions docs and queries strictly by template_id (60% train / 20% val / 20% test)."""
    rng = random.Random(seed)
    template_ids = sorted({d.template_id for d in docs})
    rng.shuffle(template_ids)

    n = len(template_ids)
    n_train = int(n * 0.6)
    n_val = int(n * 0.2)
    train_tpl = set(template_ids[:n_train])
    val_tpl = set(template_ids[n_train : n_train + n_val])
    test_tpl = set(template_ids[n_train + n_val :])

    train_docs = [d for d in docs if d.template_id in train_tpl]
    val_docs = [d for d in docs if d.template_id in val_tpl]
    test_docs = [d for d in docs if d.template_id in test_tpl]

    train_ids = {d.doc_id for d in train_docs}
    val_ids = {d.doc_id for d in val_docs}
    test_ids = {d.doc_id for d in test_docs}

    train_q = [q for q in queries if q.relevant_doc_ids.issubset(train_ids)]
    val_q = [q for q in queries if q.relevant_doc_ids.issubset(val_ids)]
    test_q = [q for q in queries if q.relevant_doc_ids.issubset(test_ids)]

    assert train_tpl.isdisjoint(val_tpl) and train_tpl.isdisjoint(test_tpl) and val_tpl.isdisjoint(test_tpl)
    return DatasetSplits(train_docs, val_docs, test_docs, train_q, val_q, test_q)
