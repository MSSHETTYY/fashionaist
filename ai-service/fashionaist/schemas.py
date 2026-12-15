"""Request/response contracts. Spring validates responses again against its own DTOs."""

from typing import Literal

from pydantic import BaseModel, Field, HttpUrl

CONFIDENCE_THRESHOLD = 0.6


class AnalyseRequest(BaseModel):
    image_url: HttpUrl = Field(description="Short-lived signed URL issued by Spring")
    image_sha256: str = Field(pattern=r"^[0-9a-f]{64}$")


class AttributeGuess(BaseModel):
    value: str
    confidence: float = Field(ge=0.0, le=1.0)
    alternatives: list[tuple[str, float]] = Field(default_factory=list)
    needs_confirmation: bool

    @classmethod
    def from_scores(cls, scores: dict[str, float]) -> "AttributeGuess":
        ranked = sorted(scores.items(), key=lambda kv: kv[1], reverse=True)
        value, confidence = ranked[0]
        return cls(
            value=value,
            confidence=round(confidence, 4),
            alternatives=[(k, round(v, 4)) for k, v in ranked[1:4]],
            needs_confirmation=confidence < CONFIDENCE_THRESHOLD,
        )


class NamedColour(BaseModel):
    name: str
    hex: str = Field(pattern=r"^#[0-9A-F]{6}$")
    share: float = Field(ge=0.0, le=1.0)


class AnalyseResponse(BaseModel):
    provider: Literal["mock", "clip"]
    simulated: bool
    attributes: dict[str, AttributeGuess]
    colours: list[NamedColour]


# --- embeddings --------------------------------------------------------------------------------

class EmbedRequest(BaseModel):
    texts: list[str] = Field(min_length=1, max_length=64)
    kind: Literal["query", "passage"] = "passage"


class EmbedResponse(BaseModel):
    model: str
    dim: int
    simulated: bool
    min_relevance: float = Field(description="Model-calibrated cosine similarity below which a match is noise")
    vectors: list[list[float]]


# --- search parsing ----------------------------------------------------------------------------

class ParseRequest(BaseModel):
    query: str = Field(min_length=1, max_length=300)


class ParseResponse(BaseModel):
    filters: dict[str, str | int]
    provider: str
    simulated: bool


# --- design edits from plain English -----------------------------------------------------------

class DesignEditRequest(BaseModel):
    prompt: str = Field(min_length=1, max_length=300)
    spec: dict
    tags: list[str] = Field(default_factory=list)


class AccessoryRequest(BaseModel):
    category: str
    colour: str | None
    path: str
    word: str


class DesignEditResponse(BaseModel):
    patches: list[dict]
    changes: list[str]
    accessories: list[AccessoryRequest]
    tags: list[str]
    unknown: list[str]
    provider: str = "rules"


# --- RAG answers -------------------------------------------------------------------------------

class Passage(BaseModel):
    id: int = Field(ge=1)
    title: str = Field(max_length=300)
    text: str = Field(max_length=4000)


class Turn(BaseModel):
    role: Literal["user", "assistant"]
    content: str = Field(max_length=2000)


class AnswerRequest(BaseModel):
    question: str = Field(min_length=1, max_length=500)
    passages: list[Passage] = Field(min_length=1, max_length=12)
    history: list[Turn] = Field(default_factory=list, max_length=12)


class AnswerResponse(BaseModel):
    answer: str
    citations: list[int]
    provider: str
    simulated: bool
    fallback: bool = False
