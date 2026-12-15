"""Plain-English design edits -> DesignSpec patches. Rule-based: free, instant, deterministic, testable.

"make it a red velvet mermaid with long sleeves and gold embroidery on the hem, add silver heels"
-> silhouette MERMAID, fabric VELVET, palette.primary ruby red, sleeves FULL, accent gold + zari border on the
   hem, and an accessory request (silver SHOES) that Spring resolves to a real catalogue product.

Matched phrases are consumed left to right, more specific patterns first ("long sleeves" before "long"), and
any leftover meaningful words are reported back, so the user learns what was not understood instead of
the edit silently guessing.
"""

from __future__ import annotations

import re
from dataclasses import dataclass, field

COLOURS = {
    # palette names
    "ivory": "#FFFFF0", "champagne": "#F7E7CE", "blush pink": "#F4C2C2", "dusty rose": "#D8A7B1", "coral": "#F08080",
    "ruby red": "#9B111E", "maroon": "#800000", "rani pink": "#E0218A", "marigold": "#EAA221", "mustard": "#D4A017",
    "sage green": "#9CAF88", "emerald": "#2E8B57", "mint": "#AAF0D1", "teal": "#008080", "powder blue": "#B0E0E6",
    "royal blue": "#4169E1", "midnight navy": "#1F2A44", "lavender": "#C8A2C8", "plum": "#673147", "silver": "#C0C0C0",
    "gold": "#D4AF37", "charcoal": "#36454F", "black": "#111111", "white": "#FFFFFF",
}
COLOUR_WORDS = {
    **{k: k for k in COLOURS},
    "red": "ruby red", "crimson": "ruby red", "scarlet": "ruby red", "wine": "maroon", "burgundy": "maroon",
    "pink": "blush pink", "blush": "blush pink", "baby pink": "blush pink", "pastel pink": "blush pink", "rose": "dusty rose",
    "hot pink": "rani pink", "fuchsia": "rani pink", "magenta": "rani pink", "peach": "coral", "orange": "marigold",
    "yellow": "mustard", "green": "emerald", "olive": "sage green", "sage": "sage green", "mint green": "mint",
    "blue": "royal blue", "light blue": "powder blue", "baby blue": "powder blue", "sky blue": "powder blue",
    "navy": "midnight navy", "navy blue": "midnight navy", "purple": "plum", "violet": "plum", "lilac": "lavender",
    "cream": "ivory", "off white": "ivory", "off-white": "ivory", "beige": "champagne", "nude": "champagne",
    "golden": "gold", "grey": "charcoal", "gray": "charcoal",
}
COLOUR_RE = "|".join(sorted((re.escape(c) for c in COLOUR_WORDS), key=len, reverse=True))

ACCESSORIES = {  # word -> (catalogue category, styling path)
    "heels": "SHOES", "shoes": "SHOES", "juttis": "SHOES", "jutti": "SHOES", "sandals": "SHOES", "pumps": "SHOES",
    "stilettos": "SHOES", "flats": "SHOES", "mojaris": "SHOES",
    "bag": "BAG", "clutch": "BAG", "potli": "BAG", "purse": "BAG", "handbag": "BAG",
    "earrings": "JEWELLERY", "jhumkas": "JEWELLERY", "jhumka": "JEWELLERY", "necklace": "JEWELLERY",
    "jewellery": "JEWELLERY", "jewelry": "JEWELLERY", "choker": "JEWELLERY",
    "dupatta": "DUPATTA", "stole": "DUPATTA", "shawl": "DUPATTA",
}
STYLING_PATH = {"SHOES": "styling.shoes", "BAG": "styling.bag", "JEWELLERY": "styling.jewellery", "DUPATTA": "styling.outerwear"}
ACC_RE = "|".join(sorted(ACCESSORIES, key=len, reverse=True))

EMBELLISHMENTS = [  # (pattern, type)
    (r"floral embroidery|flower embroidery|embroidered flowers|floral work|flowers|floral|embroidery|embroidered|threadwork", "FLORAL_EMBROIDERY"),
    (r"sequins?|sequinned|sequined|sparkles?|sparkly|glitter|shimmer|bling", "SEQUINS"),
    (r"zari(?: border| work)?|gota(?: patti)?|metallic border|gold border|border|trim", "ZARI_BORDER"),
]
ZONES = {"bodice": "BODICE", "top": "BODICE", "blouse": "BODICE", "choli": "BODICE", "chest": "BODICE",
         "skirt": "SKIRT", "hem": "HEM", "hemline": "HEM", "bottom": "HEM", "edge": "HEM",
         "sleeves": "SLEEVES", "sleeve": "SLEEVES", "arms": "SLEEVES", "dupatta": "DUPATTA"}
ZONE_RE = "|".join(sorted(ZONES, key=len, reverse=True))
DEFAULT_ZONE = {"FLORAL_EMBROIDERY": "BODICE", "SEQUINS": "SKIRT", "ZARI_BORDER": "HEM"}

SLEEVES = [
    (r"(?:long|full|full[- ]length) sleeves?|long[- ]sleeved", "FULL"),
    (r"(?:three[- ]quarter|3/4|elbow(?:[- ]length)?) sleeves?|three[- ]quarter", "THREE_QUARTER"),
    (r"short sleeves?|short[- ]sleeved", "SHORT"),
    (r"cap sleeves?|cap[- ]sleeved|puff(?:ed|y)? sleeves?", "CAP"),
    (r"sleeveless|no sleeves|without sleeves|remove (?:the )?sleeves", "SLEEVELESS"),
]
NECKLINES = [
    (r"sweetheart(?: neck(?:line)?)?", "SWEETHEART"),
    (r"(?:deep |plunging )?v[- ]?neck(?:line)?|plunging(?: neck(?:line)?)?|deep v", "V_NECK"),
    (r"(?:round|crew|high|jewel) neck(?:line)?|round", "ROUND"),
    (r"boat neck(?:line)?|boat|bateau", "BOAT"),
    (r"halter(?: neck(?:line)?)?", "HALTER"),
    (r"off[- ]the[- ]shoulders?|off[- ]shoulders?|bardot|cold shoulder", "OFF_SHOULDER"),
]
SILHOUETTES = [
    (r"a[- ]?line", "A_LINE"),
    (r"ball ?gown|princess|puffy|poofy|voluminous|full skirt|big skirt|flared skirt|flared", "BALL_GOWN"),
    (r"mermaid|fishtail|trumpet", "MERMAID"),
    (r"sheath|column|straight|bodycon|fitted|slim", "SHEATH"),
    (r"empire(?! waist)", "EMPIRE"),
]
LENGTHS = [
    (r"floor[- ]length|floor|maxi|full[- ]length|long (?:gown|dress|skirt)|to the floor", "FLOOR"),
    (r"ankle[- ]length|ankle", "ANKLE"),
    (r"midi|tea[- ]length|calf[- ]length|mid[- ]length", "MIDI"),
    (r"knee[- ]length|knee|mini|short (?:gown|dress|skirt)|cocktail length", "KNEE"),
]
WAISTS = [(r"empire waist(?:line)?|high waist(?:ed|line)?", "EMPIRE"), (r"dropped waist(?:line)?|low waist(?:ed|line)?", "DROPPED"),
          (r"natural waist(?:line)?", "NATURAL")]
FABRICS = [(r"satin", "SATIN"), (r"silk(?:en)?|banarasi|brocade", "SILK"), (r"velvet|velour", "VELVET"),
           (r"chiffon|georgette|tulle|organza|net|sheer", "CHIFFON"), (r"cotton|linen|khadi", "COTTON")]
TAGS = [(r"wedding|bridal|shaadi|reception", "WEDDING"), (r"festive|sangeet|mehendi|mehndi|haldi|diwali|eid|navratri|festival", "FESTIVE"),
        (r"cocktail", "COCKTAIL"), (r"party", "PARTY"), (r"casual|everyday|day ?time", "CASUAL"),
        (r"summer|hot weather", "SUMMER"), (r"winter|cold weather", "WINTER")]
LENGTH_ORDER = ["KNEE", "MIDI", "ANKLE", "FLOOR"]

FILLER = set("""a an the it its it's to and with make made turn into change give me i want would like please can you
could add put some more on in of for my this that dress look outfit design style colour color very bit little also but
be is are have has using use from please just really then also let lets let's go keep we so as at or new now instead
too much quite slightly something neckline neck sleeve sleeves length waist waistline fabric material silhouette
shape cut colours colors tone shade one""".split())


@dataclass
class Edit:
    patches: list[dict] = field(default_factory=list)
    changes: list[str] = field(default_factory=list)
    accessories: list[dict] = field(default_factory=list)
    tags: list[str] = field(default_factory=list)
    unknown: list[str] = field(default_factory=list)


def _label(v: str) -> str:
    return v.lower().replace("_", " ").replace("a line", "A-line")


def _shade(hex_colour: str, pct: float) -> str:
    v = int(hex_colour[1:], 16)
    rgb = [(v >> 16) & 255, (v >> 8) & 255, v & 255]
    out = [round(c + (255 - c) * pct) if pct >= 0 else round(c * (1 + pct)) for c in rgb]
    return "#" + "".join(f"{max(0, min(255, c)):02X}" for c in out)


class _Text:
    """The prompt with consumed spans blanked out, so each phrase is used once."""

    def __init__(self, s: str) -> None:
        self.s = " " + re.sub(r"\s+", " ", s.lower()).strip() + " "

    def take(self, pattern: str):
        m = re.search(rf"(?<![a-z]){pattern}(?![a-z])", self.s)
        if m:
            self.s = self.s[: m.start()] + " " * (m.end() - m.start()) + self.s[m.end():]
        return m

    def leftovers(self) -> list[str]:
        words = re.findall(r"[a-z][a-z'-]*", self.s)
        return [w for w in words if w not in FILLER and len(w) > 2]


def edit(prompt: str, spec: dict, tags: list[str] | None = None) -> Edit:
    t = _Text(prompt)
    e = Edit()
    garment = spec.get("garment", "GOWN")
    palette = dict(spec.get("palette") or {})
    embellishments = [dict(x) for x in spec.get("embellishments") or []]

    def set_(path: str, value, change: str) -> None:
        e.patches = [p for p in e.patches if p["path"] != path]
        e.patches.append({"path": path, "value": value})
        e.changes.append(change)

    # 0. the garment first: later rules depend on it ("a lehenga with embroidery on the dupatta")
    if t.take(r"lehenga|lehnga|lengha|ghagra|chaniya(?: choli)?"):
        garment = "LEHENGA"
        set_("garment", "LEHENGA", "garment: lehenga")
    elif t.take(r"gown|evening dress|ball dress"):
        garment = "GOWN"
        set_("garment", "GOWN", "garment: gown")

    # 1. removals first, so "no sequins" never adds sequins
    while m := t.take(rf"(?:remove|no|without|take off|drop|get rid of|delete) (?:the |any |all )?(?P<what>{ACC_RE}|accents?|embellishments?|decorations?|"
                      r"sequins?|sparkles?|glitter|embroidery|flowers|floral(?: embroidery)?|zari(?: border)?|borders?|trim)"):
        what = m.group("what")
        if what in ACCESSORIES:
            cat = ACCESSORIES[what]
            set_(STYLING_PATH[cat], [] if cat == "JEWELLERY" else None, f"removed the {what}")
        elif what.startswith("accent"):
            palette["accent"] = None
            set_("palette.accent", None, "removed the accent colour")
        else:
            types = {"FLORAL_EMBROIDERY", "SEQUINS", "ZARI_BORDER"} if what.startswith(("embellish", "decoration")) else \
                {typ for pat, typ in EMBELLISHMENTS if re.fullmatch(pat, what)}
            before = len(embellishments)
            embellishments = [x for x in embellishments if x["type"] not in types]
            if len(embellishments) != before:
                e.changes.append(f"removed {_label(what)}")
    if t.take(r"plain|simple|minimal(?:ist)?|no embellishments?"):
        if embellishments:
            embellishments = []
            e.changes.append("removed all embellishments")

    # 2. embellishments: "[colour] sequins on the bodice", "gold zari border on the hem" (before accessories, so
    #    "embroidery on the dupatta" is a placement, not a request for a dupatta)
    for pattern, typ in EMBELLISHMENTS:
        while m := t.take(rf"(?:(?P<colour>{COLOUR_RE}) )?(?P<what>{pattern})(?: (?:on|to|at|around|along|across|over) (?:the |her )?(?P<zone>{ZONE_RE}))?"):
            zone = ZONES.get(m.group("zone") or "", DEFAULT_ZONE[typ])
            if garment != "LEHENGA" and zone == "DUPATTA":
                zone = DEFAULT_ZONE[typ]
            embellishments = [x for x in embellishments if not (x["type"] == typ and x["zone"] == zone)]
            embellishments.append({"type": typ, "zone": zone})
            if len(embellishments) > 3:
                dropped = embellishments.pop(0)
                e.changes.append(f"made room by removing {_label(dropped['type'])} on the {dropped['zone'].lower()} (max 3)")
            e.changes.append(f"added {_label(typ)} on the {zone.lower()}")
            if m.group("colour"):
                name = COLOUR_WORDS[m.group("colour")]
                palette["accent"] = COLOURS[name]
                set_("palette.accent", COLOURS[name], f"accent colour {name} (embellishments use the accent)")

    # 3. accessories: "[add] [colour] heels / a gold clutch / jhumkas"
    while m := t.take(rf"(?:(?P<colour>{COLOUR_RE}) )?(?P<item>{ACC_RE})"):
        cat = ACCESSORIES[m.group("item")]
        colour = COLOUR_WORDS.get(m.group("colour") or "")
        e.accessories.append({"category": cat, "colour": colour, "path": STYLING_PATH[cat], "word": m.group("item")})

    # 4. shape: sleeves before neckline/length so "long sleeves" is not read as a length
    for group, path in ((SLEEVES, "sleeves"), (WAISTS, "waistline")):
        for pattern, value in group:
            if t.take(pattern):
                set_(path, value, f"{path.rstrip('s') if path == 'sleeves' else 'waistline'}: {_label(value)}")
                break
    if t.take(r"strapless"):
        set_("neckline", "SWEETHEART", "neckline: strapless sweetheart")
        set_("sleeves", "SLEEVELESS", "sleeves: sleeveless")
    for pattern, value in NECKLINES:
        if t.take(pattern):
            set_("neckline", value, f"neckline: {_label(value)}")
            break
    for pattern, value in SILHOUETTES:
        if t.take(pattern):
            set_("silhouette", value, f"silhouette: {_label(value)}")
            break
    for pattern, value in LENGTHS:
        if t.take(pattern):
            set_("length", value, f"length: {_label(value)}")
            break
    else:
        current = spec.get("length", "FLOOR")
        if t.take(r"longer"):
            nxt = LENGTH_ORDER[min(3, LENGTH_ORDER.index(current) + 1)]
            set_("length", nxt, f"length: {_label(nxt)}")
        elif t.take(r"shorter"):
            nxt = LENGTH_ORDER[max(0, LENGTH_ORDER.index(current) - 1)]
            set_("length", nxt, f"length: {_label(nxt)}")
    for pattern, value in FABRICS:
        if t.take(pattern):
            set_("fabric", value, f"fabric: {_label(value)}")
            break

    # 5. colours: "with gold accents" / "silver trim" -> accent; otherwise first colour main, second accent
    while m := t.take(rf"(?P<c>{COLOUR_RE})(?: coloured| colored)? (?:accents?|details?|detailing|belt|sash|highlights?)"):
        name = COLOUR_WORDS[m.group("c")]
        palette["accent"] = COLOURS[name]
        set_("palette.accent", COLOURS[name], f"accent colour: {name}")
    found = []
    while m := t.take(rf"(?P<c>{COLOUR_RE})"):
        found.append(COLOUR_WORDS[m.group("c")])
    if found:
        palette["primary"] = COLOURS[found[0]]
        set_("palette.primary", COLOURS[found[0]], f"main colour: {found[0]}")
    if len(found) > 1:
        palette["accent"] = COLOURS[found[1]]
        set_("palette.accent", COLOURS[found[1]], f"accent colour: {found[1]}")
    primary = palette.get("primary") or spec.get("palette", {}).get("primary", "#F4C2C2")
    if t.take(r"(?:much |a lot )darker|deeper|darker|richer"):
        set_("palette.primary", _shade(primary, -0.25), "made the colour darker")
    elif t.take(r"(?:much |a lot )?lighter|paler|softer|pastel|brighter"):
        set_("palette.primary", _shade(primary, 0.3), "made the colour lighter")

    # 6. occasion and season tags
    current_tags = list(tags or [])
    for pattern, tag in TAGS:
        if t.take(pattern) and tag not in current_tags and tag not in e.tags:
            e.tags.append(tag)
            e.changes.append(f"tagged {tag.lower()}")

    if embellishments != (spec.get("embellishments") or []):
        set_("embellishments", embellishments, "")
        e.changes = [c for c in e.changes if c]
    e.unknown = t.leftovers()
    return e
