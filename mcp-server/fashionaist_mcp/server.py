"""FashionAIst MCP server.

Exposes the platform to any MCP client (Claude Desktop, Claude Code, Cursor, ...) as tools:
search the catalogue, ask the RAG stylist assistant, create and refine designs, get stylist
reviews, complete challenges and submit designs for a quote.

Run (stdio):   fashionaist-mcp
Configure:     FASHIONAIST_API_URL (default http://localhost:8080),
               FASHIONAIST_EMAIL + FASHIONAIST_PASSWORD, or FASHIONAIST_TOKEN
"""

from __future__ import annotations

import hashlib
import os
from functools import lru_cache
from typing import Annotated, Any, Literal

from mcp.server.mcpserver import MCPServer
from mcp_types import ToolAnnotations
from pydantic import Field

from fashionaist_mcp.client import FashionAIstClient

Garment = Literal["GOWN", "LEHENGA"]
Silhouette = Literal["A_LINE", "BALL_GOWN", "MERMAID", "SHEATH", "EMPIRE"]
Neckline = Literal["SWEETHEART", "V_NECK", "ROUND", "BOAT", "HALTER", "OFF_SHOULDER"]
Sleeves = Literal["SLEEVELESS", "CAP", "SHORT", "THREE_QUARTER", "FULL"]
Length = Literal["KNEE", "MIDI", "ANKLE", "FLOOR"]
Waistline = Literal["NATURAL", "EMPIRE", "DROPPED"]
Fabric = Literal["COTTON", "CHIFFON", "SATIN", "SILK", "VELVET"]
Category = Literal["GOWN", "LEHENGA", "SHOES", "BAG", "JEWELLERY", "DUPATTA", "OUTERWEAR"]
Occasion = Literal["WEDDING", "FESTIVE", "COCKTAIL", "CASUAL", "PARTY"]
Tag = Literal["WEDDING", "FESTIVE", "COCKTAIL", "CASUAL", "PARTY", "SUMMER", "WINTER"]
Hex = Annotated[str, Field(pattern=r"^#[0-9A-Fa-f]{6}$", description="Colour as #RRGGBB")]

READ = ToolAnnotations(read_only_hint=True, open_world_hint=False)
WRITE = ToolAnnotations(read_only_hint=False, destructive_hint=False, idempotent_hint=False, open_world_hint=False)
IDEMPOTENT_WRITE = ToolAnnotations(read_only_hint=False, destructive_hint=False, idempotent_hint=True, open_world_hint=False)

mcp = MCPServer(
    "FashionAIst",
    version="0.1.0",
    instructions=(
        "FashionAIst is a fashion design platform for gowns and lehengas. Use ask_fashion_assistant for style "
        "questions (it answers from FashionAIst's style guides and catalogue, with citations). Use search tools to "
        "find real products; never invent products or prices. Designs are DesignSpec documents: create one with "
        "create_design, refine it with update_design, and use stylist_review for explainable suggestions. "
        "Prices are estimates in Indian rupees (INR), not quotes. Confirm with the user before submit_design_for_quote."
    ),
)


@lru_cache
def api() -> FashionAIstClient:
    return FashionAIstClient(
        base_url=os.environ.get("FASHIONAIST_API_URL", "http://localhost:8080"),
        email=os.environ.get("FASHIONAIST_EMAIL"),
        password=os.environ.get("FASHIONAIST_PASSWORD"),
        token=os.environ.get("FASHIONAIST_TOKEN"),
    )


def _product(p: dict) -> dict:
    keys = ("id", "name", "category", "colourName", "colourHex", "fabric", "silhouette", "occasion", "priceInr", "tenantName")
    return {k: p.get(k) for k in keys if p.get(k) is not None}


def _scored(items: list[dict]) -> list[dict]:
    return [{**_product(s["product"]), "similarity": round(s["similarity"], 3)} for s in items]


def _design(d: dict) -> dict:
    return {"id": d["id"], "name": d["name"], "version": d["version"], "tags": d["tags"],
            "estimatedPriceInr": d["estimatedPrice"], "spec": d["spec"]}


# --- discover -------------------------------------------------------------------------------

@mcp.tool(annotations=READ)
def search_products(
    query: Annotated[str | None, Field(description="Keywords in name or description")] = None,
    category: Category | None = None,
    colour: Annotated[str | None, Field(description="Colour name, e.g. 'sage green'")] = None,
    occasion: Occasion | None = None,
    fabric: Fabric | None = None,
    max_price_inr: Annotated[int | None, Field(ge=1)] = None,
    limit: Annotated[int, Field(ge=1, le=30)] = 10,
) -> dict:
    """Filter the FashionAIst catalogue (gowns, lehengas, shoes, bags, jewellery, dupattas, outerwear)."""
    page = api().get("/api/v1/products", q=query, category=category, colour=colour, occasion=occasion,
                     fabric=fabric, priceMax=max_price_inr, size=limit)
    return {"total": page["total"], "products": [_product(p) for p in page["items"]]}


@mcp.tool(annotations=READ)
def natural_language_search(query: Annotated[str, Field(max_length=300)]) -> dict:
    """Search with a plain-English request like 'emerald lehenga for a sangeet under 15k'.
    Returns the structured filters it understood, exact matches, and semantically similar products."""
    r = api().post("/api/v1/search/natural", {"query": query})
    return {"understoodFilters": r["filters"], "exactMatches": [_product(p) for p in r["products"]],
            "similar": _scored(r["semantic"])}


@mcp.tool(annotations=READ)
def get_product(product_id: str, include_similar: bool = True) -> dict:
    """Full details of one product, optionally with the most similar products (vector search)."""
    p = api().get(f"/api/v1/products/{product_id}")
    out: dict[str, Any] = {**_product(p), "description": p["description"]}
    if include_similar:
        out["similar"] = _scored(api().get(f"/api/v1/products/{product_id}/similar", limit=4))
    return out


# --- RAG assistant ------------------------------------------------------------------------------

@mcp.tool(annotations=READ)
def ask_fashion_assistant(
    question: Annotated[str, Field(max_length=500)],
    design_id: Annotated[str | None, Field(description="Optional: ground the answer in one of the user's designs")] = None,
) -> dict:
    """Ask FashionAIst's stylist assistant about colours, fabrics, silhouettes, occasions, styling, care,
    sizing or how the platform works (XP, challenges, orders, privacy). Answers are retrieved from
    FashionAIst's style guides and catalogue (RAG) and cite their sources."""
    r = api().post("/api/v1/assistant/ask", {"question": question, "designId": design_id})
    return {
        "answer": r["answer"],
        "sources": [{"n": c["id"], "kind": c["kind"], "title": c["title"], "source": c["source"],
                     **({"productId": c["productId"]} if c.get("productId") else {})} for c in r["citations"]],
        "generatedBy": r["provider"],
    }


# --- designs ------------------------------------------------------------------------------------

@mcp.tool(annotations=READ)
def list_my_designs() -> list[dict]:
    """The signed-in user's saved designs, newest first."""
    return [{"id": d["id"], "name": d["name"], "version": d["version"], "garment": d["spec"]["garment"],
             "fabric": d["spec"]["fabric"], "tags": d["tags"], "estimatedPriceInr": d["estimatedPrice"]}
            for d in api().get("/api/v1/designs")]


@mcp.tool(annotations=READ)
def get_design(design_id: str) -> dict:
    """One design with its full DesignSpec and current version."""
    return _design(api().get(f"/api/v1/designs/{design_id}"))


@mcp.tool(annotations=WRITE)
def create_design(
    garment: Garment,
    silhouette: Silhouette,
    neckline: Neckline,
    sleeves: Sleeves,
    length: Length,
    fabric: Fabric,
    primary_colour: Hex,
    accent_colour: Hex | None = None,
    waistline: Waistline = "NATURAL",
    embellishments: Annotated[list[dict] | None, Field(
        description="Up to 3, e.g. [{'type': 'ZARI_BORDER', 'zone': 'HEM'}]. Types: FLORAL_EMBROIDERY, SEQUINS, "
                    "ZARI_BORDER. Zones: BODICE, SKIRT, HEM, SLEEVES, DUPATTA.")] = None,
    name: Annotated[str | None, Field(max_length=120)] = None,
    tags: list[Tag] | None = None,
) -> dict:
    """Create and save a new original design. Returns it with its price estimate (INR) and earns XP."""
    spec = {
        "schemaVersion": 1, "garment": garment, "silhouette": silhouette, "neckline": neckline, "sleeves": sleeves,
        "length": length, "waistline": waistline, "fabric": fabric,
        "palette": {"primary": primary_colour.upper(), "accent": accent_colour.upper() if accent_colour else None},
        "embellishments": embellishments or [], "source": {"kind": "BLANK"},
    }
    return _design(api().post("/api/v1/designs", {"name": name, "spec": spec, "tags": tags or []}))


@mcp.tool(annotations=WRITE)
def update_design(
    design_id: str,
    changes: Annotated[list[dict], Field(description=(
        "Field changes as [{'path': ..., 'value': ...}]. Paths: garment, silhouette, neckline, sleeves, length, "
        "waistline, fabric, palette.primary, palette.accent, embellishments, styling.shoes, styling.bag, "
        "styling.jewellery (list of product ids), styling.outerwear."))],
    name: str | None = None,
    tags: list[Tag] | None = None,
) -> dict:
    """Save a new version of a design with the given changes (uses optimistic locking)."""
    return _design(api().update_design(design_id, changes, name, tags))


@mcp.tool(annotations=WRITE)
def edit_design_with_words(
    design_id: str,
    instruction: Annotated[str, Field(max_length=300, description="e.g. 'make it emerald silk with gold embroidery on the hem and silver heels'")],
) -> dict:
    """Change a saved design by describing it in plain English, the same as the Playground's prompt bar.
    Saves the result as a new version and reports exactly what changed and any words it did not understand."""
    current = api().get(f"/api/v1/designs/{design_id}")
    r = api().post("/api/v1/designs/prompt", {"prompt": instruction, "spec": current["spec"], "tags": current["tags"]})
    if not r["changes"]:
        return {"changes": [], "notUnderstood": r["unknown"], "note": "Nothing was changed."}
    res = api().request("PUT", f"/api/v1/designs/{design_id}", json={"name": current["name"], "spec": r["spec"], "tags": r["tags"]},
                        headers={"If-Match": f'"{current["version"]}"'})
    return {"changes": r["changes"], "notUnderstood": r["unknown"], "design": _design(res.json())}


@mcp.tool(annotations=READ)
def stylist_review(design_id: str, budget_inr: Annotated[int | None, Field(ge=1)] = None) -> dict:
    """Explainable suggestions from the AI stylist (colour harmony, proportion, occasion, budget,
    accessories from the real catalogue). Each has an id; apply chosen ones with apply_stylist_suggestions."""
    r = api().post(f"/api/v1/designs/{design_id}/stylist-review", {"budget": budget_inr})
    return {"summary": r["summary"], "estimatedPriceInr": r["estimatedPrice"],
            "suggestions": [{"id": s["id"], "category": s["category"], "message": s["message"],
                             "why": s["rationale"]} for s in r["suggestions"]]}


@mcp.tool(annotations=WRITE)
def apply_stylist_suggestions(design_id: str, suggestion_ids: list[str], budget_inr: int | None = None) -> dict:
    """Accept stylist suggestions by id: re-runs the review and saves their changes as a new design version."""
    review = api().post(f"/api/v1/designs/{design_id}/stylist-review", {"budget": budget_inr})
    chosen = [s for s in review["suggestions"] if s["id"] in set(suggestion_ids)]
    if not chosen:
        return {"applied": [], "note": "None of those suggestions apply to the current version any more."}
    patches = [p for s in chosen for p in s["patch"]]
    return {"applied": [s["id"] for s in chosen], "design": _design(api().update_design(design_id, patches))}


@mcp.tool(annotations=READ)
def shop_closest_match(design_id: str, limit: Annotated[int, Field(ge=1, le=12)] = 4) -> list[dict]:
    """Real catalogue products closest to a custom design (embedding search), to buy something similar today."""
    return _scored(api().get(f"/api/v1/designs/{design_id}/closest-match", limit=limit))


# --- gamification and orders ---------------------------------------------------------------------

@mcp.tool(annotations=READ)
def my_progress() -> dict:
    """XP, level, badges and challenge status for the signed-in user."""
    p = api().get("/api/v1/gamification/profile")
    return {"xp": p["xp"], "level": p["level"], "levelName": p["levelName"], "nextLevelXp": p["nextLevelXp"],
            "badges": [b["name"] for b in p["badges"] if b["earned"]],
            "challenges": [{"id": c["id"], "title": c["title"], "xp": c["xpReward"], "completed": c["completed"],
                            "description": c["description"]} for c in p["challenges"]]}


@mcp.tool(annotations=IDEMPOTENT_WRITE)
def complete_challenge(challenge_id: str, design_id: str) -> dict:
    """Submit a saved design for a challenge. The server checks the rule; XP is awarded at most once."""
    return api().post(f"/api/v1/gamification/challenges/{challenge_id}/complete", {"designId": design_id})


@mcp.tool(annotations=IDEMPOTENT_WRITE)
def submit_design_for_quote(
    design_id: str,
    retailer: Annotated[str, Field(description="Retailer slug or name, e.g. 'aurora-couture' or 'Saffron Threads'")],
    note: Annotated[str | None, Field(max_length=1000)] = None,
) -> dict:
    """Send a design to a retailer for a price quote (creates a custom order). Confirm with the user first.
    Safe to retry: the same design version and retailer never create a second order."""
    retailers = api().get("/api/v1/retailers")
    match = next((r for r in retailers if retailer.lower() in (r["slug"].lower(), r["name"].lower())), None)
    if match is None:
        return {"error": f"Unknown retailer '{retailer}'.", "retailers": [r["name"] for r in retailers]}
    design = api().get(f"/api/v1/designs/{design_id}")
    key = hashlib.sha256(f"mcp:{design_id}:{design['version']}:{match['id']}".encode()).hexdigest()[:64]
    order = api().post("/api/v1/orders", {"designId": design_id, "tenantId": match["id"], "note": note},
                       headers={"Idempotency-Key": key})
    return {"orderId": order["id"], "status": order["status"], "retailer": order["tenantName"],
            "estimatedPriceInr": order["estimatedPrice"]}


@mcp.tool(annotations=READ)
def list_orders() -> list[dict]:
    """Custom orders: the customer's own, or the retailer's incoming orders for a retailer account."""
    return [{"id": o["id"], "design": o["designName"], "retailer": o["tenantName"], "status": o["status"],
             "estimatedPriceInr": o["estimatedPrice"], "summary": o["designSummary"]} for o in api().get("/api/v1/orders")]


@mcp.tool(annotations=READ)
def retailer_insights(include_demo_data: bool = True) -> dict:
    """Retailer accounts only: demand vs. stock from what customers design, top colours, searches and views."""
    return api().get("/api/v1/retailer/analytics", includeSeeded=include_demo_data)


# --- resources and prompts ------------------------------------------------------------------------

@mcp.resource("fashionaist://design-options", mime_type="application/json")
def design_options() -> dict:
    """Every allowed DesignSpec value, so a client can build valid designs."""
    from typing import get_args

    return {name: list(get_args(t)) for name, t in {
        "garment": Garment, "silhouette": Silhouette, "neckline": Neckline, "sleeves": Sleeves, "length": Length,
        "waistline": Waistline, "fabric": Fabric, "tags": Tag}.items()} | {
        "embellishmentTypes": ["FLORAL_EMBROIDERY", "SEQUINS", "ZARI_BORDER"],
        "embellishmentZones": ["BODICE", "SKIRT", "HEM", "SLEEVES", "DUPATTA"]}


@mcp.prompt()
def design_for_occasion(occasion: str, budget_inr: str = "", notes: str = "") -> str:
    """Plan and create an outfit for an occasion, grounded in FashionAIst's style guides and catalogue."""
    return (
        f"I need an outfit for: {occasion}."
        + (f" My budget is ₹{budget_inr}." if budget_inr else "")
        + (f" Notes: {notes}." if notes else "")
        + "\n\n1. Use ask_fashion_assistant to check what colours, fabrics and silhouettes suit this occasion."
        "\n2. Create a design with create_design that follows that advice (tag it with the occasion)."
        "\n3. Run stylist_review (with my budget if given) and apply the suggestions that make sense."
        "\n4. Show me the final design, its estimate, and shop_closest_match results. Cite the style guide sources."
    )


def main() -> None:
    mcp.run()


if __name__ == "__main__":
    main()
