"""Deterministic mock: the same image hash always gives the same attributes.

Used in CI and as the circuit-breaker fallback, so tests never call a real model.
"""

import random

from fashionaist.schemas import AnalyseRequest, AnalyseResponse, AttributeGuess, NamedColour

# Option lists mirror contracts/design-spec.schema.json.
OPTIONS: dict[str, list[str]] = {
    "garment": ["GOWN", "LEHENGA"],
    "silhouette": ["A_LINE", "BALL_GOWN", "MERMAID", "SHEATH", "EMPIRE"],
    "neckline": ["SWEETHEART", "V_NECK", "ROUND", "BOAT", "HALTER", "OFF_SHOULDER"],
    "sleeves": ["SLEEVELESS", "CAP", "SHORT", "THREE_QUARTER", "FULL"],
    "length": ["KNEE", "MIDI", "ANKLE", "FLOOR"],
    "fabric": ["COTTON", "CHIFFON", "SATIN", "SILK", "VELVET"],
}

PALETTE = [
    ("dusty rose", "#D8A7B1"),
    ("sage green", "#9CAF88"),
    ("champagne", "#F7E7CE"),
    ("midnight navy", "#1F2A44"),
    ("ivory", "#FFFFF0"),
    ("emerald", "#2E8B57"),
]


class MockVisionProvider:
    def analyse(self, request: AnalyseRequest) -> AnalyseResponse:
        rng = random.Random(request.image_sha256)
        attributes = {}
        for name, options in OPTIONS.items():
            weights = [rng.random() ** 3 for _ in options]  # skewed, so some are confident
            total = sum(weights)
            attributes[name] = AttributeGuess.from_scores(
                {opt: w / total for opt, w in zip(options, weights)}
            )

        picks = rng.sample(PALETTE, 2)
        colours = [
            NamedColour(name=picks[0][0], hex=picks[0][1], share=0.7),
            NamedColour(name=picks[1][0], hex=picks[1][1], share=0.3),
        ]
        return AnalyseResponse(provider="mock", simulated=True, attributes=attributes, colours=colours)
