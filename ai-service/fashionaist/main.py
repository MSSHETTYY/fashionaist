"""Internal AI service. Called only by Spring, never exposed to the browser.

Every provider is free and local, chosen by environment variables:
  FASHIONAIST_VISION_PROVIDER     mock (default) | clip
  FASHIONAIST_EMBEDDING_PROVIDER  hash (default) | fastembed
  FASHIONAIST_ANSWER_PROVIDER     extractive (default) | ollama
"""

from functools import lru_cache

from fastapi import Depends, FastAPI
from pydantic_settings import BaseSettings, SettingsConfigDict

from fashionaist import design_editor, search_parser
from fashionaist.answer import Answerer, get_answerer
from fashionaist.embeddings import DIM, Embedder, get_embedder
from fashionaist.providers import VisionProvider, get_vision_provider
from fashionaist.schemas import (
    AnalyseRequest,
    AnalyseResponse,
    AnswerRequest,
    AnswerResponse,
    DesignEditRequest,
    DesignEditResponse,
    EmbedRequest,
    EmbedResponse,
    ParseRequest,
    ParseResponse,
)


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_prefix="FASHIONAIST_")
    vision_provider: str = "mock"
    embedding_provider: str = "hash"
    answer_provider: str = "extractive"
    ollama_url: str = "http://localhost:11434"
    ollama_model: str = "llama3.2:3b"
    ollama_timeout_seconds: float = 75.0


@lru_cache
def settings() -> Settings:
    return Settings()


@lru_cache
def vision_provider() -> VisionProvider:
    return get_vision_provider(settings().vision_provider)


@lru_cache
def embedder() -> Embedder:
    return get_embedder(settings().embedding_provider)


@lru_cache
def answerer() -> Answerer:
    s = settings()
    return get_answerer(s.answer_provider, s.ollama_url, s.ollama_model, s.ollama_timeout_seconds)


app = FastAPI(title="FashionAIst AI service", version="0.2.0")


@app.get("/health")
def health() -> dict[str, str]:
    s = settings()
    return {"status": "UP", "visionProvider": s.vision_provider, "embeddingProvider": s.embedding_provider,
            "answerProvider": s.answer_provider}


@app.post("/v1/vision/analyse", response_model=AnalyseResponse)
def analyse(request: AnalyseRequest, provider: VisionProvider = Depends(vision_provider)) -> AnalyseResponse:
    return provider.analyse(request)


@app.post("/v1/embeddings", response_model=EmbedResponse)
def embed(request: EmbedRequest, model: Embedder = Depends(embedder)) -> EmbedResponse:
    vectors = model.embed(request.texts, request.kind)
    return EmbedResponse(model=model.model, dim=DIM, simulated=model.simulated, min_relevance=model.min_relevance,
                         vectors=vectors)


@app.post("/v1/search/parse", response_model=ParseResponse)
def parse(request: ParseRequest) -> ParseResponse:
    return ParseResponse(filters=search_parser.parse(request.query), provider="rules", simulated=False)


@app.post("/v1/design/edit", response_model=DesignEditResponse)
def design_edit(request: DesignEditRequest) -> DesignEditResponse:
    e = design_editor.edit(request.prompt, request.spec, request.tags)
    return DesignEditResponse(patches=e.patches, changes=e.changes, accessories=e.accessories, tags=e.tags,
                              unknown=e.unknown)


@app.post("/v1/assistant/answer", response_model=AnswerResponse)
def answer(request: AnswerRequest, model: Answerer = Depends(answerer)) -> AnswerResponse:
    return model.answer(request)
