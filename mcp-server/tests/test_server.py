import asyncio
import json

import httpx
import pytest

from fashionaist_mcp import server
from fashionaist_mcp.client import ApiError, FashionAIstClient, apply_patches

DESIGN = {
    "id": "d1", "name": "Blush", "version": 3, "tags": ["WEDDING"], "estimatedPrice": 6600,
    "spec": {"schemaVersion": 1, "garment": "GOWN", "silhouette": "A_LINE", "neckline": "SWEETHEART", "sleeves": "CAP",
             "length": "FLOOR", "waistline": "NATURAL", "fabric": "SATIN",
             "palette": {"primary": "#F4C2C2", "accent": None}, "embellishments": [], "source": {"kind": "BLANK"}},
}


class FakeApi:
    """Records requests and answers like the Spring API."""

    def __init__(self) -> None:
        self.calls: list[httpx.Request] = []
        self.logins = 0
        self.expire_next = False

    def __call__(self, request: httpx.Request) -> httpx.Response:
        self.calls.append(request)
        path = request.url.path
        if path == "/api/v1/auth/login":
            self.logins += 1
            body = json.loads(request.content)
            if body["password"] != "demo1234":
                return httpx.Response(401, json={"detail": "Invalid email or password"})
            return httpx.Response(200, json={"accessToken": f"tok{self.logins}"})
        if self.expire_next:
            self.expire_next = False
            return httpx.Response(401)
        if path == "/api/v1/designs/d1" and request.method == "GET":
            return httpx.Response(200, json=DESIGN)
        if path == "/api/v1/designs/d1" and request.method == "PUT":
            if request.headers.get("If-Match") != '"3"':
                return httpx.Response(412, json={"detail": "Design was changed elsewhere"})
            body = json.loads(request.content)
            return httpx.Response(200, json={**DESIGN, "version": 4, "spec": body["spec"]})
        if path == "/api/v1/designs/d1/stylist-review":
            return httpx.Response(200, json={"summary": "1 suggestion", "estimatedPrice": 6600, "suggestions": [
                {"id": "colour-accent", "category": "COLOUR", "priority": 60, "message": "Add a silver accent",
                 "rationale": "Silver suits light shades.", "patch": [{"path": "palette.accent", "value": "#C0C0C0"}]}]})
        if path == "/api/v1/assistant/ask":
            return httpx.Response(200, json={"answer": "Velvet suits winter weddings [1].", "provider": "extractive",
                                             "simulated": False, "fallback": False, "retrieved": 3, "citations": [
                {"id": 1, "kind": "KNOWLEDGE", "title": "Fabric guide › Velvet", "source": "fabrics.md",
                 "productId": None, "snippet": "...", "similarity": 0.4}]})
        if path == "/api/v1/designs/prompt":
            body = json.loads(request.content)
            return httpx.Response(200, json={"spec": {**body["spec"], "fabric": "VELVET"}, "tags": body["tags"],
                                             "changes": ["fabric: velvet"], "unknown": ["pockets"], "estimatedPrice": 6750,
                                             "description": "..."})
        if path == "/api/v1/retailers":
            return httpx.Response(200, json=[{"id": "t1", "slug": "aurora-couture", "name": "Aurora Couture"}])
        if path == "/api/v1/orders" and request.method == "POST":
            assert request.headers["Idempotency-Key"]
            return httpx.Response(201, json={"id": "o1", "status": "SUBMITTED", "tenantName": "Aurora Couture",
                                             "estimatedPrice": 6600})
        return httpx.Response(404, json={"detail": "Not found"})


@pytest.fixture
def fake(monkeypatch):
    api = FakeApi()
    client = FashionAIstClient("http://api", "customer@fashionaist.demo", "demo1234", transport=httpx.MockTransport(api))
    monkeypatch.setattr(server, "api", lambda: client)
    return api


def test_tools_are_registered_with_schemas():
    tools = asyncio.run(server.mcp.list_tools())
    names = {t.name for t in tools}
    assert {"ask_fashion_assistant", "search_products", "natural_language_search", "create_design", "update_design",
            "stylist_review", "apply_stylist_suggestions", "complete_challenge", "submit_design_for_quote"} <= names
    create = next(t for t in tools if t.name == "create_design")
    assert create.input_schema["properties"]["fabric"]["enum"] == ["COTTON", "CHIFFON", "SATIN", "SILK", "VELVET"]
    ask = next(t for t in tools if t.name == "ask_fashion_assistant")
    assert ask.annotations.read_only_hint is True


def test_assistant_tool_returns_answer_with_sources(fake):
    out = server.ask_fashion_assistant("What should I wear to a winter wedding?")
    assert "[1]" in out["answer"]
    assert out["sources"][0]["source"] == "fabrics.md"


def test_apply_suggestions_sends_patch_with_if_match(fake):
    out = server.apply_stylist_suggestions("d1", ["colour-accent"])
    assert out["applied"] == ["colour-accent"]
    assert out["design"]["spec"]["palette"]["accent"] == "#C0C0C0"
    assert out["design"]["version"] == 4


def test_edit_design_with_words_saves_a_new_version(fake):
    out = server.edit_design_with_words("d1", "make it velvet with pockets")
    assert out["changes"] == ["fabric: velvet"] and out["notUnderstood"] == ["pockets"]
    assert out["design"]["spec"]["fabric"] == "VELVET" and out["design"]["version"] == 4


def test_submit_for_quote_uses_a_stable_idempotency_key(fake):
    server.submit_design_for_quote("d1", "Aurora Couture")
    server.submit_design_for_quote("d1", "aurora-couture")
    keys = [r.headers["Idempotency-Key"] for r in fake.calls if r.url.path == "/api/v1/orders"]
    assert len(keys) == 2 and keys[0] == keys[1]


def test_unknown_retailer_lists_the_options(fake):
    out = server.submit_design_for_quote("d1", "nope")
    assert out["retailers"] == ["Aurora Couture"]


def test_expired_token_triggers_one_relogin(fake):
    server.get_design("d1")
    fake.expire_next = True
    assert server.get_design("d1")["id"] == "d1"
    assert fake.logins == 2


def test_api_errors_carry_the_server_detail(fake):
    with pytest.raises(ApiError, match="404: Not found"):
        server.get_design("missing")


def test_bad_credentials_give_a_clear_message():
    client = FashionAIstClient("http://api", "x@y.z", "wrong", transport=httpx.MockTransport(FakeApi()))
    with pytest.raises(ApiError, match="login failed"):
        client.get("/api/v1/designs")


def test_apply_patches_handles_nested_paths_without_mutating():
    spec = {"palette": {"primary": "#000000"}, "fabric": "SILK"}
    out = apply_patches(spec, [{"path": "palette.accent", "value": "#FFFFFF"}, {"path": "styling.shoes", "value": "p1"}])
    assert out["palette"] == {"primary": "#000000", "accent": "#FFFFFF"}
    assert out["styling"] == {"shoes": "p1"}
    assert "accent" not in spec["palette"]


def test_design_options_resource_lists_enums():
    opts = server.design_options()
    assert "LEHENGA" in opts["garment"] and "ZARI_BORDER" in opts["embellishmentTypes"]
