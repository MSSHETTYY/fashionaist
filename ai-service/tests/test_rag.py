import json
import math
import threading
from http.server import BaseHTTPRequestHandler, HTTPServer

from fastapi.testclient import TestClient

from fashionaist.answer import ExtractiveAnswerer, OllamaAnswerer
from fashionaist.embeddings import DIM, HashEmbedder, tokens
from fashionaist.main import app
from fashionaist.schemas import AnswerRequest, Passage

client = TestClient(app)


def cosine(a: list[float], b: list[float]) -> float:
    return sum(x * y for x, y in zip(a, b))


# --- embeddings ------------------------------------------------------------------------------

def test_embeddings_endpoint_returns_unit_vectors():
    res = client.post("/v1/embeddings", json={"texts": ["maroon velvet lehenga", "silver heels"], "kind": "passage"})
    assert res.status_code == 200
    body = res.json()
    assert body["model"] == "hash-384-v1" and body["dim"] == DIM
    assert body["min_relevance"] == 0.15
    for v in body["vectors"]:
        assert len(v) == DIM
        assert math.isclose(math.sqrt(sum(x * x for x in v)), 1.0, rel_tol=1e-6)


def test_hash_embeddings_are_deterministic_and_rank_related_text_higher():
    e = HashEmbedder()
    q, close, far = e.embed(["maroon velvet lehenga for a winter wedding",
                             "Maroon Velvet Lehenga Set for wedding celebrations",
                             "Silver strappy block heels for parties"], "passage")
    assert e.embed(["maroon velvet lehenga for a winter wedding"], "query")[0] == q
    assert cosine(q, close) > cosine(q, far)


def test_synonyms_and_spelling_variants_are_normalised():
    assert tokens("Burgundy lehnga") == ["maroon", "lehenga"]
    assert tokens("bridal juttis") == ["wedding", "shoes"]


def test_empty_text_still_gives_a_valid_vector():
    v = HashEmbedder().embed(["the and of"], "query")[0]
    assert any(x != 0 for x in v)


def test_semantic_model_separates_on_and_off_topic_questions():
    """The calibrated cut-off must keep fashion questions and drop unrelated ones (needs the [semantic] extra)."""
    import pytest

    pytest.importorskip("fastembed")
    from fashionaist.embeddings import FastEmbedder

    e = FastEmbedder()
    passage = e.embed(["Fabric guide > Velvet\nVelvet is ideal for winter weddings and evening receptions; "
                       "it traps heat, so avoid it in summer."], "passage")[0]
    on = cosine(e.embed(["What fabric should I wear to a winter wedding?"], "query")[0], passage)
    off = cosine(e.embed(["best pizza recipe"], "query")[0], passage)
    assert on >= e.min_relevance > off


def test_rejects_oversized_batches():
    assert client.post("/v1/embeddings", json={"texts": ["x"] * 65}).status_code == 422


# --- natural-language search parsing ---------------------------------------------------------

def parse(q: str) -> dict:
    res = client.post("/v1/search/parse", json={"query": q})
    assert res.status_code == 200
    return res.json()["filters"]


def test_parses_category_colour_occasion_and_budget():
    assert parse("sage green lehenga for a sangeet under 8k") == {
        "category": "LEHENGA", "colour": "sage green", "occasion": "FESTIVE", "priceMax": 8000}


def test_parses_fabric_silhouette_and_rupee_amounts():
    assert parse("navy satin mermaid gown below ₹12,500") == {
        "category": "GOWN", "colour": "midnight navy", "fabric": "SATIN", "silhouette": "MERMAID", "priceMax": 12500}


def test_longest_colour_wins():
    assert parse("dusty rose dress")["colour"] == "dusty rose"


def test_unknown_words_add_no_filters():
    assert parse("something nice") == {}


# --- RAG answers -------------------------------------------------------------------------------

PASSAGES = [
    {"id": 1, "title": "Fabric guide › Velvet",
     "text": "Velvet is plush, warm and rich. It is ideal for winter weddings and evening receptions. "
             "Velvet traps heat, so avoid it for summer."},
    {"id": 2, "title": "Fabric guide › Cotton",
     "text": "Cotton is breathable and ideal for day events and summer. It reads as daywear."},
]


def test_extractive_answer_quotes_relevant_sentences_with_citations():
    res = client.post("/v1/assistant/answer", json={"question": "What fabric should I wear to a winter wedding?",
                                                    "passages": PASSAGES})
    assert res.status_code == 200
    body = res.json()
    assert body["provider"] == "extractive"
    assert "winter weddings" in body["answer"] and "[1]" in body["answer"]
    assert 1 in body["citations"]


def test_extractive_answer_never_invents_text():
    req = AnswerRequest(question="velvet in summer?", passages=[Passage(**p) for p in PASSAGES])
    answer = ExtractiveAnswerer().answer(req).answer
    body_lines = [line[2:].rsplit(" [", 1)[0] for line in answer.splitlines() if line.startswith("- ")]
    corpus = " ".join(p["text"] for p in PASSAGES)
    assert body_lines and all(line in corpus for line in body_lines)


def test_answer_requires_passages():
    assert client.post("/v1/assistant/answer", json={"question": "hi", "passages": []}).status_code == 422


class _FakeOllama(BaseHTTPRequestHandler):
    def do_POST(self):  # noqa: N802
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        prompt = payload["messages"][-1]["content"]
        assert "<passages>" in prompt and payload["stream"] is False
        reply = {"message": {"role": "assistant", "content": "Choose velvet for a winter wedding [1]. Not [9]."}}
        data = json.dumps(reply).encode()
        self.send_response(200)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args):
        pass


def test_ollama_answer_keeps_only_valid_citations():
    server = HTTPServer(("127.0.0.1", 0), _FakeOllama)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        answerer = OllamaAnswerer(f"http://127.0.0.1:{server.server_port}", "llama3.2:3b", 5, ExtractiveAnswerer())
        res = answerer.answer(AnswerRequest(question="winter wedding fabric?", passages=[Passage(**p) for p in PASSAGES]))
        assert res.provider == "ollama:llama3.2:3b"
        assert res.citations == [1]
        assert res.fallback is False
    finally:
        server.shutdown()


class _RecordingOllama(_FakeOllama):
    seen: list[dict] = []

    def do_POST(self):  # noqa: N802
        payload = json.loads(self.rfile.read(int(self.headers["Content-Length"])))
        _RecordingOllama.seen.append(payload)
        data = json.dumps({"message": {"content": "Velvet [1], see also [6]."}}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def test_ollama_gets_a_prompt_budget_and_cannot_cite_unseen_passages():
    long_text = "Velvet is warm and rich for winter. " * 40
    passages = [Passage(id=i, title=f"P{i}", text=long_text) for i in range(1, 8)]
    server = HTTPServer(("127.0.0.1", 0), _RecordingOllama)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        answerer = OllamaAnswerer(f"http://127.0.0.1:{server.server_port}", "llama3.2:1b", 5, ExtractiveAnswerer())
        res = answerer.answer(AnswerRequest(question="winter fabric?", passages=passages))
    finally:
        server.shutdown()
    prompt = _RecordingOllama.seen[-1]["messages"][-1]["content"]
    assert "[4] P4" in prompt and "[5] P5" not in prompt
    assert len(prompt) < 4 * 520 + 200
    assert _RecordingOllama.seen[-1]["options"]["num_ctx"] == 2048
    assert res.citations == [1]  # [6] was never shown to the model


class _UncitedOllama(_FakeOllama):
    def do_POST(self):  # noqa: N802
        self.rfile.read(int(self.headers["Content-Length"]))
        data = json.dumps({"message": {"content": "Hand wash silk in cold water."}}).encode()
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def test_uncited_generated_answer_falls_back_to_quoting_sources():
    server = HTTPServer(("127.0.0.1", 0), _UncitedOllama)
    threading.Thread(target=server.serve_forever, daemon=True).start()
    try:
        answerer = OllamaAnswerer(f"http://127.0.0.1:{server.server_port}", "llama3.2:1b", 5, ExtractiveAnswerer())
        res = answerer.answer(AnswerRequest(question="velvet in winter?", passages=[Passage(**p) for p in PASSAGES]))
    finally:
        server.shutdown()
    assert res.fallback is True and res.provider == "extractive"
    assert "Hand wash" not in res.answer


def test_trim_cuts_at_sentence_boundaries():
    from fashionaist.answer import trim

    assert trim("Short.", 100) == "Short."
    assert trim("One sentence here. Two sentence here. Three.", 25) == "One sentence here."


def test_ollama_unreachable_falls_back_to_extractive():
    answerer = OllamaAnswerer("http://127.0.0.1:9", "llama3.2:3b", 1, ExtractiveAnswerer())
    res = answerer.answer(AnswerRequest(question="winter wedding fabric?", passages=[Passage(**p) for p in PASSAGES]))
    assert res.fallback is True
    assert res.provider == "extractive"
