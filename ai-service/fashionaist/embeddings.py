"""Text embeddings for semantic search and RAG. Both providers are free and run locally.

- ``hash`` (default): deterministic feature hashing of words and word pairs into 384 dimensions.
  No model download, instant, identical in CI and production. It captures shared vocabulary
  (lexical similarity), not meaning, so "maroon velvet lehenga" finds maroon velvet lehengas but
  "burgundy" does not match "maroon" unless the synonym table maps it.
- ``fastembed``: BAAI/bge-small-en-v1.5 (MIT licence, 384 dims, ~130 MB, ONNX on CPU, no torch).
  A real semantic model: install the ``[semantic]`` extra and set FASHIONAIST_EMBEDDING_PROVIDER=fastembed.

Both produce 384-dim unit vectors, so the pgvector column never changes. The model name travels
with every response; Spring re-embeds stored rows when it changes.
"""

from __future__ import annotations

import hashlib
import math
import re
from typing import Protocol

DIM = 384

# Small domain synonym table: spelling variants and near-synonyms customers actually type.
SYNONYMS = {
    "lehnga": "lehenga", "lengha": "lehenga", "lehngas": "lehenga", "ghagra": "lehenga", "chaniya": "lehenga",
    "dress": "gown", "dresses": "gown", "frock": "gown", "gowns": "gown",
    "burgundy": "maroon", "wine": "maroon", "crimson": "red", "scarlet": "red",
    "pink": "pink", "blush": "pink", "rose": "pink", "fuchsia": "rani", "magenta": "rani",
    "olive": "green", "sage": "green", "mint": "green", "emerald": "green",
    "navy": "blue", "cobalt": "blue", "sapphire": "blue",
    "yellow": "mustard", "haldi": "mustard", "marigold": "mustard",
    "cream": "ivory", "offwhite": "ivory", "beige": "champagne", "nude": "champagne",
    "heels": "shoes", "sandals": "shoes", "footwear": "shoes", "jutti": "shoes", "juttis": "shoes", "mojari": "shoes",
    "purse": "bag", "clutch": "bag", "potli": "bag",
    "necklace": "jewellery", "earrings": "jewellery", "jewelry": "jewellery", "jhumka": "jewellery", "jhumkas": "jewellery",
    "choker": "jewellery", "tikka": "jewellery",
    "shawl": "dupatta", "stole": "dupatta", "chunni": "dupatta",
    "shaadi": "wedding", "marriage": "wedding", "bridal": "wedding", "reception": "wedding",
    "sangeet": "festive", "mehendi": "festive", "mehndi": "festive", "diwali": "festive", "eid": "festive", "navratri": "festive",
    "cocktail": "cocktail", "party": "party", "casual": "casual",
    "winter": "winter", "cold": "winter", "summer": "summer", "hot": "summer",
    "wash": "care", "washing": "care", "clean": "care", "cleaning": "care", "laundry": "care", "iron": "care",
    "ironing": "care", "steam": "care", "maintain": "care",
}

STOPWORDS = {
    "a", "an", "the", "and", "or", "of", "for", "to", "in", "on", "with", "is", "it", "my", "me", "i", "what", "which",
    "how", "should", "can", "do", "does", "be", "are", "this", "that", "at", "by", "as", "from", "so", "if", "you", "your",
}

TOKEN = re.compile(r"[a-z0-9]+")


def tokens(text: str) -> list[str]:
    out = []
    for raw in TOKEN.findall(text.lower()):
        if raw in STOPWORDS:
            continue
        if raw in SYNONYMS:
            out.append(SYNONYMS[raw])
            continue
        word = raw
        if len(word) > 4 and word.endswith("s") and not word.endswith("ss"):
            word = SYNONYMS.get(word[:-1], word[:-1])  # crude plural stemming: "gowns" -> "gown"
        out.append(word)
    return out


class Embedder(Protocol):
    model: str
    simulated: bool
    min_relevance: float

    def embed(self, texts: list[str], kind: str) -> list[list[float]]: ...


class HashEmbedder:
    """Signed feature hashing (the "hashing trick") with sublinear term weighting, L2-normalised."""

    model = "hash-384-v1"
    simulated = True
    # Cosine similarity below which a passage is not relevant. Calibrated on the knowledge base:
    # on-topic questions score >= 0.20, off-topic ones <= 0.10.
    min_relevance = 0.15

    def embed(self, texts: list[str], kind: str) -> list[list[float]]:
        return [self._one(t) for t in texts]

    @staticmethod
    def _bucket(feature: str) -> tuple[int, float]:
        h = hashlib.blake2b(feature.encode(), digest_size=8).digest()
        return int.from_bytes(h[:4], "little") % DIM, (1.0 if h[4] & 1 else -1.0)

    def _one(self, text: str) -> list[float]:
        toks = tokens(text)
        counts: dict[str, float] = {}
        for t in toks:
            counts[t] = counts.get(t, 0) + 1.0
        for a, b in zip(toks, toks[1:]):
            counts[a + "_" + b] = counts.get(a + "_" + b, 0) + 0.5
        vec = [0.0] * DIM
        for feature, c in counts.items():
            i, sign = self._bucket(feature)
            vec[i] += sign * (1 + math.log(c))
        norm = math.sqrt(sum(v * v for v in vec))
        if norm == 0:
            # pgvector cannot compute cosine distance for a zero vector; use a fixed tiny direction.
            vec[0] = 1.0
            return vec
        return [v / norm for v in vec]


class FastEmbedder:
    """BAAI/bge-small-en-v1.5 via fastembed (ONNX Runtime, CPU). Queries get the model's search prefix."""

    simulated = False
    # bge-small scores unrelated text far higher than the hash embedder. Calibrated on the knowledge
    # base: on-topic questions scored 0.65-0.83, off-topic ones (cooking, cars, code) 0.46-0.55.
    min_relevance = 0.60

    def __init__(self, model_name: str = "BAAI/bge-small-en-v1.5") -> None:
        import os

        from fastembed import TextEmbedding  # optional dependency: pip install .[semantic]

        self.model = model_name
        # The Docker image downloads the model at build time into FASTEMBED_CACHE_PATH, so it starts offline.
        self._model = TextEmbedding(model_name=model_name, cache_dir=os.environ.get("FASTEMBED_CACHE_PATH"))

    def embed(self, texts: list[str], kind: str) -> list[list[float]]:
        if kind == "query":
            vectors = self._model.query_embed(texts)
        else:
            vectors = self._model.passage_embed(texts)
        return [v.tolist() for v in vectors]


def get_embedder(name: str) -> Embedder:
    if name == "hash":
        return HashEmbedder()
    if name == "fastembed":
        return FastEmbedder()
    raise ValueError(f"Unknown embedding provider: {name}")
