from fastapi.testclient import TestClient

from fashionaist.main import app
from fashionaist.schemas import CONFIDENCE_THRESHOLD

client = TestClient(app)
SHA = "a" * 64


def analyse(sha: str = SHA) -> dict:
    res = client.post("/v1/vision/analyse", json={"image_url": "http://minio:9000/x.jpg", "image_sha256": sha})
    assert res.status_code == 200, res.text
    return res.json()


def test_mock_is_flagged_simulated():
    body = analyse()
    assert body["provider"] == "mock"
    assert body["simulated"] is True


def test_mock_is_deterministic_per_image_hash():
    assert analyse() == analyse()
    assert analyse() != analyse("b" * 64)


def test_low_confidence_attributes_need_confirmation():
    for attr in analyse()["attributes"].values():
        assert attr["needs_confirmation"] == (attr["confidence"] < CONFIDENCE_THRESHOLD)


def test_rejects_malformed_hash():
    res = client.post("/v1/vision/analyse", json={"image_url": "http://minio:9000/x.jpg", "image_sha256": "nope"})
    assert res.status_code == 422
