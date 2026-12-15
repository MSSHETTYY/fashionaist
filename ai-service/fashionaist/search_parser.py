"""Natural-language shopping query -> structured catalogue filters, with rules (free, deterministic).

"sage green lehenga for a sangeet under 8k" -> {category: LEHENGA, colour: sage green,
occasion: FESTIVE, priceMax: 8000}. Whatever the rules don't consume stays as free text in ``q``
only when it looks like a product word, so filters never become impossible to satisfy.
"""

from __future__ import annotations

import re

CATEGORIES = {
    "LEHENGA": ["lehenga", "lehnga", "lengha", "ghagra", "chaniya choli"],
    "GOWN": ["gown", "dress", "frock", "maxi"],
    "SHOES": ["shoes", "heels", "sandals", "juttis", "jutti", "mojari", "pumps", "wedges", "mules", "boots", "footwear"],
    "BAG": ["bag", "clutch", "potli", "purse"],
    "JEWELLERY": ["jewellery", "jewelry", "earrings", "necklace", "jhumka", "jhumkas", "choker", "tikka", "studs"],
    "DUPATTA": ["dupatta", "chunni", "stole"],
    "OUTERWEAR": ["cape", "shrug", "jacket", "outerwear"],
}

OCCASIONS = {
    "WEDDING": ["wedding", "shaadi", "bridal", "reception", "marriage", "engagement"],
    "FESTIVE": ["festive", "sangeet", "mehendi", "mehndi", "haldi", "diwali", "eid", "navratri", "puja", "festival"],
    "COCKTAIL": ["cocktail"],
    "PARTY": ["party", "birthday", "night out", "prom"],
    "CASUAL": ["casual", "everyday", "day out", "brunch", "office"],
}

FABRICS = {"COTTON": ["cotton"], "CHIFFON": ["chiffon", "georgette"], "SATIN": ["satin"],
           "SILK": ["silk", "banarasi", "kanjeevaram"], "VELVET": ["velvet"]}

SILHOUETTES = {"A_LINE": ["a-line", "a line", "aline"], "BALL_GOWN": ["ball gown", "ballgown", "princess"],
               "MERMAID": ["mermaid", "fishtail"], "SHEATH": ["sheath", "column", "bodycon"], "EMPIRE": ["empire"]}

# Longest names first so "dusty rose" wins over "rose" and "midnight navy" over "navy".
COLOURS = {
    "midnight navy": "midnight navy", "navy": "midnight navy", "dusty rose": "dusty rose", "blush pink": "blush pink",
    "blush": "blush pink", "baby pink": "blush pink", "rani pink": "rani pink", "hot pink": "rani pink", "fuchsia": "rani pink",
    "ruby red": "ruby red", "red": "ruby red", "maroon": "maroon", "burgundy": "maroon", "wine": "maroon",
    "sage green": "sage green", "sage": "sage green", "emerald": "emerald", "bottle green": "emerald", "mint": "mint",
    "teal": "teal", "powder blue": "powder blue", "royal blue": "royal blue", "blue": "royal blue",
    "lavender": "lavender", "lilac": "lavender", "plum": "plum", "purple": "plum", "coral": "coral", "peach": "coral",
    "marigold": "marigold", "mustard": "mustard", "yellow": "mustard", "ivory": "ivory", "cream": "ivory",
    "off white": "ivory", "champagne": "champagne", "beige": "champagne", "gold": "gold", "golden": "gold",
    "silver": "silver", "black": "black", "white": "white", "green": "emerald", "pink": "blush pink",
}

PRICE = re.compile(
    r"(?:under|below|less than|upto|up to|within|max(?:imum)?|budget(?: of)?|<)\s*(?:rs\.?|inr|₹)?\s*([\d,]+(?:\.\d+)?)\s*(k|thousand|lakh|l)?",
    re.IGNORECASE,
)


def _find(text: str, table: dict[str, list[str]]) -> str | None:
    for key, words in table.items():
        for w in sorted(words, key=len, reverse=True):
            if re.search(rf"\b{re.escape(w)}\b", text):
                return key
    return None


def _price(text: str) -> int | None:
    m = PRICE.search(text)
    if not m:
        return None
    value = float(m.group(1).replace(",", ""))
    unit = (m.group(2) or "").lower()
    if unit in ("k", "thousand"):
        value *= 1_000
    elif unit in ("lakh", "l"):
        value *= 100_000
    return int(value)


def parse(query: str) -> dict:
    text = " " + query.lower().strip() + " "
    filters: dict = {}
    if (category := _find(text, CATEGORIES)) is not None:
        filters["category"] = category
    if (occasion := _find(text, OCCASIONS)) is not None:
        filters["occasion"] = occasion
    if (fabric := _find(text, FABRICS)) is not None:
        filters["fabric"] = fabric
    if (silhouette := _find(text, SILHOUETTES)) is not None:
        filters["silhouette"] = silhouette
    for phrase in sorted(COLOURS, key=len, reverse=True):
        if re.search(rf"\b{re.escape(phrase)}\b", text):
            filters["colour"] = COLOURS[phrase]
            break
    if (price := _price(text)) is not None:
        filters["priceMax"] = price
    return filters
