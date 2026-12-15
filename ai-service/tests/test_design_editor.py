from fastapi.testclient import TestClient

from fashionaist.design_editor import edit
from fashionaist.main import app

SPEC = {"schemaVersion": 1, "garment": "GOWN", "silhouette": "A_LINE", "neckline": "SWEETHEART", "sleeves": "CAP",
        "length": "FLOOR", "waistline": "NATURAL", "fabric": "SATIN", "palette": {"primary": "#F4C2C2", "accent": "#C0C0C0"},
        "embellishments": [], "source": {"kind": "BLANK"}}


def patches(e) -> dict:
    return {p["path"]: p["value"] for p in e.patches}


def test_full_sentence_sets_every_attribute():
    e = edit("make it a red velvet mermaid with long sleeves and an off shoulder neckline", SPEC)
    p = patches(e)
    assert p["silhouette"] == "MERMAID"
    assert p["fabric"] == "VELVET"
    assert p["palette.primary"] == "#9B111E"
    assert p["sleeves"] == "FULL"
    assert p["neckline"] == "OFF_SHOULDER"
    assert "length" not in p  # "long sleeves" is not a length
    assert e.unknown == []


def test_embellishment_with_colour_and_zone_sets_the_accent():
    e = edit("add gold embroidery on the hem", SPEC)
    p = patches(e)
    assert p["embellishments"] == [{"type": "FLORAL_EMBROIDERY", "zone": "HEM"}]
    assert p["palette.accent"] == "#D4AF37"


def test_zari_border_and_sequins_default_zones():
    p = patches(edit("add a zari border and some sparkle", SPEC))
    assert {"type": "ZARI_BORDER", "zone": "HEM"} in p["embellishments"]
    assert {"type": "SEQUINS", "zone": "SKIRT"} in p["embellishments"]


def test_embroidery_on_the_dupatta_is_a_placement_not_an_accessory():
    lehenga = {**SPEC, "garment": "LEHENGA"}
    e = edit("floral embroidery on the dupatta", lehenga)
    assert patches(e)["embellishments"] == [{"type": "FLORAL_EMBROIDERY", "zone": "DUPATTA"}]
    assert e.accessories == []


def test_switching_to_lehenga_in_the_same_sentence_allows_dupatta_placement():
    e = edit("turn it into a lehenga with gold embroidery on the dupatta", SPEC)
    p = patches(e)
    assert p["garment"] == "LEHENGA"
    assert p["embellishments"] == [{"type": "FLORAL_EMBROIDERY", "zone": "DUPATTA"}]


def test_accessories_are_requested_for_the_catalogue():
    e = edit("add silver heels and a gold clutch", SPEC)
    assert [(a.get("category"), a.get("colour")) for a in e.accessories] == [("SHOES", "silver"), ("BAG", "gold")]
    assert "palette.primary" not in patches(e)  # accessory colours don't recolour the dress


def test_removals_win_over_additions():
    spec = {**SPEC, "embellishments": [{"type": "SEQUINS", "zone": "SKIRT"}, {"type": "ZARI_BORDER", "zone": "HEM"}]}
    e = edit("remove the sequins and no bag", spec)
    p = patches(e)
    assert p["embellishments"] == [{"type": "ZARI_BORDER", "zone": "HEM"}]
    assert p["styling.bag"] is None


def test_at_most_three_embellishments():
    spec = {**SPEC, "embellishments": [{"type": "SEQUINS", "zone": "SKIRT"}, {"type": "ZARI_BORDER", "zone": "HEM"},
                                       {"type": "FLORAL_EMBROIDERY", "zone": "BODICE"}]}
    e = edit("add sequins on the sleeves", spec)
    assert len(patches(e)["embellishments"]) == 3
    assert any("max 3" in c for c in e.changes)


def test_relative_edits():
    assert patches(edit("make it shorter", SPEC))["length"] == "ANKLE"
    darker = patches(edit("a bit darker please", SPEC))["palette.primary"]
    assert darker != SPEC["palette"]["primary"] and int(darker[1:3], 16) < 0xF4


def test_two_colours_mean_main_and_accent():
    p = patches(edit("emerald with gold accents", SPEC))
    assert p["palette.primary"] == "#2E8B57" and p["palette.accent"] == "#D4AF37"


def test_switch_garment_and_tag_occasion():
    e = edit("turn it into a lehenga for my sangeet in winter", SPEC)
    assert patches(e)["garment"] == "LEHENGA"
    assert e.tags == ["FESTIVE", "WINTER"]


def test_unknown_words_are_reported_not_guessed():
    e = edit("add pockets and a cape made of feathers", SPEC)
    assert "pockets" in e.unknown and "feathers" in e.unknown
    assert e.patches == []


def test_strapless_implies_sleeveless_sweetheart():
    p = patches(edit("strapless please", SPEC))
    assert p["neckline"] == "SWEETHEART" and p["sleeves"] == "SLEEVELESS"


def test_endpoint():
    res = TestClient(app).post("/v1/design/edit", json={"prompt": "blue chiffon ball gown", "spec": SPEC})
    assert res.status_code == 200
    body = res.json()
    assert {"path": "fabric", "value": "CHIFFON"} in body["patches"]
    assert body["provider"] == "rules"
